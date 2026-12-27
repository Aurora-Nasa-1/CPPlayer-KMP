@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package cp.player.app.ui.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.carousel.CarouselItemDrawInfo
import androidx.compose.material3.rememberSliderState
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import coil3.compose.AsyncImage
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.formatTimeMs
import cp.player.app.ui.util.rememberCoverImageRequest
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Material 3 Expressive 官方 7 种核心有机多边形序列（与 `LoadingIndicatorDefaults` 同源），
 * 用于封面裁剪、形状徽章与个性化造型选择。
 */
val CpCoverPolygons: List<RoundedPolygon>
    get() = listOf(
        MaterialShapes.SoftBurst,
        MaterialShapes.Cookie9Sided,
        MaterialShapes.Pentagon,
        MaterialShapes.Pill,
        MaterialShapes.Sunny,
        MaterialShapes.Cookie4Sided,
        MaterialShapes.Oval,
    )

/**
 * 把归一化后的 `RoundedPolygon` 或两个多边形之间的 `Morph` 按当前容器尺寸缩放并居中为 Compose [Shape]。
 */
class CpMorphShape(
    private val start: RoundedPolygon,
    private val morph: Morph? = null,
    private val progress: Float = 0f,
) : Shape {
    private val resolvedMorph: Morph = morph ?: Morph(start, start)
    private val resolvedProgress: Float = if (morph != null) progress else 0f

    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val path = resolvedMorph.toPath(resolvedProgress, Path())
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

    override fun equals(other: Any?): Boolean =
        other is CpMorphShape &&
            other.start === start &&
            other.morph === morph &&
            other.progress == progress

    override fun hashCode(): Int {
        var result = start.hashCode()
        result = 31 * result + (morph?.hashCode() ?: 0)
        result = 31 * result + progress.hashCode()
        return result
    }
}

/**
 * 连续圆角（squircle）形状：委托给 [cp.player.app.ui.theme.SmoothCornerShape]，
 * 采用与 Figma / iOS `CALayerCornerCurve.continuous` 一致的「三次贝塞尔过渡段 + 标准圆弧」
 * G1 连续曲线，圆角半径与 45° 顶点位置和同参数 `RoundedCornerShape` 完全一致。
 *
 * 纯 Compose [Path] 实现，commonMain / 桌面 / Android 通用 —— 不依赖 Android-only 的
 * racra `AbsoluteSmoothCornerShape`（那条路在桌面 JVM 源集拿不到 `android.graphics`）。
 *
 * [smoothness] 为 `4` 时对应 60% 连续圆角手感，`2` 退化为标准圆弧。静态形状、无自带动画；
 * 需要按压形变时配合 `graphicsLayer` 或动画换半径即可。
 */
class CpSmoothCornerShape(
    private val cornerRadius: Dp,
    private val smoothness: Float = 4f,
) : Shape {
    private val delegate = cp.player.app.ui.theme.SmoothCornerShape(cornerRadius, smoothness)

    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline = delegate.createOutline(size, layoutDirection, density)

    override fun equals(other: Any?): Boolean =
        other is CpSmoothCornerShape &&
            other.cornerRadius == cornerRadius &&
            other.smoothness == smoothness

    override fun hashCode(): Int = 31 * cornerRadius.hashCode() + smoothness.hashCode()
}

/** 按稳定键值映射到 7 种有机多边形之一（同一首歌始终对应同一轮廓）。 */
fun cpArtworkPolygonForKey(key: String): RoundedPolygon {
    val polygons = CpCoverPolygons
    val idx = ((key.hashCode() % polygons.size) + polygons.size) % polygons.size
    return polygons[idx]
}

/** [cpArtworkPolygonForKey] 对应的 [Shape] 快捷工厂。 */
fun cpArtworkShapeForKey(key: String): Shape = CpMorphShape(cpArtworkPolygonForKey(key))

/**
 * 嵌入有机多边形色块内的 M3E 图标徽章（用于空状态、默认头像、分类浏览卡等）。
 */
@Composable
fun CpShapeBadge(
    icon: ImageVector,
    polygon: RoundedPolygon,
    size: Dp,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
) {
    Surface(
        modifier = modifier.size(size),
        shape = remember(polygon) { CpMorphShape(polygon) },
        color = containerColor,
        contentColor = contentColor,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(size * 0.45f))
        }
    }
}

/**
 * M3E organic avatar: a stable [MaterialShapes] preset clipped portrait.
 *
 * The same account keeps the same silhouette because the preset is chosen from a
 * stable key; when no key is supplied it falls back to Cookie9Sided, matching
 * the library profile hero. Small list avatars therefore stay readable while
 * large account avatars get the expressive shape moment.
 */
@Composable
fun CpAvatar(
    url: String?,
    size: Dp,
    modifier: Modifier = Modifier,
    shapeKey: String? = null,
    containerColor: Color = cpNestedSurface(),
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val polygon = if (shapeKey.isNullOrBlank()) {
        MaterialShapes.Cookie9Sided
    } else {
        cpArtworkPolygonForKey(shapeKey)
    }
    val shape = remember(polygon) { CpMorphShape(polygon) }
    Surface(
        modifier = modifier.size(size),
        shape = shape,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                Icons.Filled.Person,
                contentDescription = null,
                modifier = Modifier.size(size * 0.45f),
            )
            if (!url.isNullOrBlank()) {
                AsyncImage(
                    model = rememberCoverImageRequest(url, targetPx = 256),
                    contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

/**
 * 轮廓贴合缓冲指示器容器：缓冲超过 350ms 后封面微缩至 0.94x，并沿任意 [shape]（含有机多边形）
 * 外缘绘制 18% 弧长的循环流光弧线，替代遮挡封面的传统转圈。
 */
@Composable
fun CpBufferingArtwork(
    buffering: Boolean,
    shape: Shape,
    modifier: Modifier = Modifier,
    bufferingKey: Any? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val visible by produceState(initialValue = false, buffering, bufferingKey) {
        value = false
        if (buffering) {
            delay(350)
            value = true
        }
    }
    val transition = updateTransition(targetState = visible && buffering, label = "cp-buffering-artwork")
    val scale by transition.animateFloat(
        transitionSpec = { tween(250) },
        label = "cp-buffering-scale",
    ) { active -> if (active) 0.94f else 1f }
    val opacity by transition.animateFloat(
        transitionSpec = { tween(if (targetState) 200 else 160) },
        label = "cp-buffering-alpha",
    ) { active -> if (active) 1f else 0f }

    Box(modifier) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(shape),
            content = content,
        )
        if (opacity > 0f) {
            CpCoverBufferingIndicator(shape = shape, opacity = opacity)
        }
    }
}

@Composable
private fun CpCoverBufferingIndicator(
    shape: Shape,
    opacity: Float,
) {
    val progress by rememberInfiniteTransition(label = "cp-cover-buffering").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing)),
        label = "cp-outline-progress",
    )
    val color = MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .fillMaxSize()
            .drawWithCache {
                val stroke = 1.5.dp.toPx().coerceAtMost(size.minDimension * 0.018f)
                val inset = stroke * 0.6f
                val outline = shape.createOutline(
                    Size(
                        (size.width - inset * 2f).coerceAtLeast(1f),
                        (size.height - inset * 2f).coerceAtLeast(1f),
                    ),
                    layoutDirection,
                    this,
                )
                val path = Path().apply {
                    when (outline) {
                        is Outline.Generic -> addPath(outline.path)
                        is Outline.Rounded -> addRoundRect(outline.roundRect)
                        is Outline.Rectangle -> addRect(outline.rect)
                    }
                }
                val measure = PathMeasure().apply { setPath(path, true) }
                val segment = Path()
                val activeStroke = Stroke(stroke, cap = StrokeCap.Round)
                onDrawBehind {
                    val length = measure.length
                    if (length > 0f) {
                        val start = progress * length
                        val end = start + length * 0.18f
                        segment.reset()
                        measure.getSegment(start, end.coerceAtMost(length), segment, true)
                        if (end > length) {
                            measure.getSegment(0f, end - length, segment, true)
                        }
                        translate(inset, inset) {
                            drawPath(segment, color = color, alpha = opacity, style = activeStroke)
                        }
                    }
                }
            },
    )
}

/**
 * 按压锁存：松手后额外保持 [holdMillis]（默认 140ms），确保轻触也能完整展示形变与挤让反馈。
 */
@Composable
fun rememberPressLatch(
    pressed: Boolean,
    holdMillis: Long = 140L,
): Boolean {
    var latched by remember { mutableStateOf(pressed) }
    LaunchedEffect(pressed) {
        if (pressed) {
            latched = true
        } else {
            delay(holdMillis)
            latched = false
        }
    }
    return latched
}

/**
 * 顶部滚动圆角裁剪遮罩：列表上滑时卡片自然收进页头底缘，底部分区与横向溢流不受影响。
 */
fun Modifier.cpScrollViewport(
    horizontalInset: Dp = 0.dp,
    topInset: Dp = 0.dp,
    cornerFraction: Float = 1f,
    maxRadius: Dp = 28.dp,
): Modifier = drawWithCache {
    val top = topInset.toPx().coerceIn(0f, size.height)
    val inset = horizontalInset.toPx().coerceIn(0f, size.width / 2f)
    val radius = (maxRadius.toPx() * cornerFraction.coerceIn(0f, 1f))
        .coerceAtMost((size.width - inset * 2f) / 2f)
        .coerceAtMost((size.height - top).coerceAtLeast(0f))
    val outline = Path().apply {
        addRoundRect(
            RoundRect(
                Rect(inset, top, size.width - inset, size.height),
                topLeft = CornerRadius(radius),
                topRight = CornerRadius(radius),
            ),
        )
        addRect(Rect(0f, top + radius, size.width, size.height))
    }
    onDrawWithContent {
        clipPath(outline) {
            this@onDrawWithContent.drawContent()
        }
    }
}

/** 定位当前正在播放曲目的色调圆形动作按钮。 */
@Composable
fun CpLocatePlayingButton(
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    FilledTonalIconButton(
        onClick = onClick,
        enabled = enabled,
        shapes = IconButtonDefaults.shapes(),
        modifier = modifier.size(48.dp),
    ) {
        Icon(Icons.Rounded.MyLocation, contentDescription = contentDescription)
    }
}

/**
 * M3E 块状粗条滑块（用于音量、输出设备、均衡器等高辨识度调节控件）。
 *
 * 32dp 粗轨内部自带图标与标签，随填充进度跨越 15% / 90% 自动翻转为高对比度反色，
 * 搭配带间隙光环的 4×48dp 竖条滑块。
 */
@Composable
fun CpChunkySlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onValueChangeFinished: (() -> Unit)? = null,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true,
    leadingIcon: ImageVector? = null,
    trailingLabel: String? = null,
    contentDescription: String? = null,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    activeContentColor: Color = MaterialTheme.colorScheme.onPrimary,
    inactiveTrackColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    inactiveContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    haloColor: Color = MaterialTheme.colorScheme.secondaryContainer,
) {
    val clamped = value.coerceIn(valueRange.start, valueRange.endInclusive)
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-5f)
    var dragging by remember { mutableStateOf(false) }
    val sliderState = rememberSliderState(
        value = clamped,
        steps = steps,
        trackRange = valueRange,
    )
    LaunchedEffect(clamped) {
        if (!dragging) sliderState.value = clamped
    }
    Slider(
        state = sliderState,
        onValueChange = {
            dragging = true
            sliderState.value = it
            onValueChange(it)
        },
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(
                if (contentDescription != null) {
                    Modifier.semantics { this.contentDescription = contentDescription }
                } else {
                    Modifier
                },
            ),
        enabled = enabled,
        onValueChangeFinished = {
            dragging = false
            onValueChangeFinished?.invoke()
        },
        colors = SliderDefaults.colors(
            thumbColor = Color.Transparent,
            activeTrackColor = Color.Transparent,
            inactiveTrackColor = Color.Transparent,
        ),
        thumb = {
            Box(
                Modifier
                    .size(12.dp, 48.dp)
                    .zIndex(1f)
                    .background(haloColor, RoundedCornerShape(6.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(4.dp, 48.dp)
                        .background(
                            if (enabled) activeColor else activeColor.copy(alpha = 0.45f),
                            RoundedCornerShape(2.dp),
                        ),
                )
            }
        },
        track = { state: SliderState ->
            val fraction = ((state.value - valueRange.start) / span).coerceIn(0f, 1f)
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(inactiveTrackColor)
                    .semantics(mergeDescendants = true) {},
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(fraction)
                        .background(if (enabled) activeColor else activeColor.copy(alpha = 0.45f)),
                )
                if (leadingIcon != null || trailingLabel != null) {
                    Row(
                        Modifier.fillMaxSize().padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (leadingIcon != null) {
                            Icon(
                                imageVector = leadingIcon,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = if (fraction > 0.15f) activeContentColor else inactiveContentColor,
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        if (trailingLabel != null) {
                            CpText(
                                text = trailingLabel,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (fraction > 0.90f) activeContentColor else inactiveContentColor,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        },
    )
}

/**
 * 胶囊扩展快速滚动条：平时为 8dp 竖胶囊，拖拽时经 `fastSpatialSpec` 弹簧扩至 28dp
 * 并在轨道留出断口，同时在左侧浮出当前索引字母/分组气泡。
 */
@Composable
fun CpExpressiveFastScrollbar(
    state: LazyListState,
    labels: List<String>,
    headerCount: Int = 0,
    modifier: Modifier = Modifier,
    contentDescription: String = "",
) {
    if (labels.size < 2 || (!state.canScrollForward && !state.canScrollBackward)) return
    val scope = rememberCoroutineScope()
    var scrollJob by remember { mutableStateOf<Job?>(null) }
    var height by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf(false) }
    var dragY by remember { mutableFloatStateOf(0f) }
    val handle = with(LocalDensity.current) { 48.dp.toPx() }
    val travel = (height - handle).coerceAtLeast(1f)
    val position by remember(state, headerCount, labels.size) {
        derivedStateOf {
            if (!state.canScrollForward) {
                1f
            } else {
                val first = state.layoutInfo.visibleItemsInfo.firstOrNull {
                    it.index == state.firstVisibleItemIndex
                }
                val fraction = state.firstVisibleItemScrollOffset.toFloat() /
                    (first?.size ?: 1).coerceAtLeast(1)
                ((state.firstVisibleItemIndex - headerCount + fraction) / (labels.size - 1))
                    .coerceIn(0f, 1f)
            }
        }
    }
    val fraction = if (dragging) ((dragY - handle / 2f) / travel).coerceIn(0f, 1f) else position
    val index = (fraction * (labels.size - 1)).roundToInt().coerceIn(labels.indices)
    val hoverSource = remember { MutableInteractionSource() }
    val hovered by hoverSource.collectIsHoveredAsState()
    val active = dragging || hovered || state.isScrollInProgress
    val scheme = MaterialTheme.colorScheme
    val thumbWidth by animateDpAsState(
        targetValue = when {
            dragging -> 28.dp
            hovered -> 12.dp
            else -> 8.dp
        },
        animationSpec = CpMotion.spatialFast(),
        label = "cp-fast-scroll-handle",
    )

    // 拉首字母条是程序化跳转，scrollToItem 不走手指滚动链，也就不会触发壳层顶栏
    // 的 exitUntilCollapsed 收缩。跳转前先量出目标与当前列表位置的位移差，按真实
    // 滚动的符号（向下滚 available.y < 0）喂给同一个 nestedScrollConnection，
    // 让顶栏像手指直接滑列表那样跟手收缩；回拉到列表顶部时同一路回差会把顶栏展开。
    // 桌面窗口 chrome 接管顶栏时没有这条壳层栏（LocalShellTopBarScrollState 为 null
    // 或被 takeIf 掉），这里自然跳过。位移只取方向与量级：往后为正、往前为负，
    // 跨项按 1024px 折算，保证一次大幅跳转必定越过顶栏收缩阈值。
    val topBarBehavior by rememberUpdatedState(
        LocalShellTopBarScrollState.current
            ?.takeIf { !LocalWindowChromeActive.current }
            ?.let { TopAppBarDefaults.exitUntilCollapsedScrollBehavior(state = it) }
    )

    fun seek(value: Float) {
        val target = (value.coerceIn(0f, 1f) * (labels.size - 1)).roundToInt()
        val current = state.firstVisibleItemIndex - headerCount
        if (target != current) {
            topBarBehavior?.nestedScrollConnection?.onPreScroll(
                available = Offset(0f, -(target - current).toFloat() * 1024f),
                source = NestedScrollSource.SideEffect,
            )
        }
        scrollJob?.cancel()
        scrollJob = scope.launch { state.scrollToItem(headerCount + target) }
    }

    Box(modifier) {
        if (dragging) {
            val bubbleLabel = labels.getOrElse(index) { "" }
            if (bubbleLabel.isNotEmpty()) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset {
                            IntOffset(-40.dp.roundToPx(), (fraction * travel).roundToInt())
                        },
                    shape = RoundedCornerShape(16.dp),
                    color = scheme.primaryContainer,
                    contentColor = scheme.onPrimaryContainer,
                ) {
                    CpText(
                        text = bubbleLabel,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                    )
                }
            }
        }

        Canvas(
            Modifier
                .align(Alignment.CenterEnd)
                .width(24.dp)
                .fillMaxHeight()
                .hoverable(hoverSource)
                .onSizeChanged { height = it.height }
                .semantics {
                    if (contentDescription.isNotEmpty()) {
                        this.contentDescription = contentDescription
                    }
                    progressBarRangeInfo = ProgressBarRangeInfo(position, 0f..1f)
                    setProgress {
                        seek(it)
                        true
                    }
                }
                .pointerInput(labels.size, headerCount, height) {
                    val halfHandle = handle / 2f
                    fun clampY(y: Float): Float =
                        y.coerceIn(halfHandle, (height - halfHandle).coerceAtLeast(halfHandle))
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        dragging = true
                        try {
                            dragY = clampY(down.position.y)
                            seek((dragY - halfHandle) / travel)
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                val deltaY = change.positionChange().y
                                if (deltaY != 0f) {
                                    change.consume()
                                    dragY = clampY(dragY + deltaY)
                                    seek((dragY - halfHandle) / travel)
                                }
                            }
                        } finally {
                            dragging = false
                        }
                    }
                },
        ) {
            val x = size.width - 4.dp.toPx()
            val top = fraction * travel
            val gap = 8.dp.toPx()
            if (active) {
                if (top > gap) {
                    drawLine(
                        scheme.secondaryContainer,
                        Offset(x, 0f),
                        Offset(x, top - gap),
                        2.dp.toPx(),
                        StrokeCap.Round,
                    )
                }
                if (top + handle + gap < size.height) {
                    drawLine(
                        scheme.secondaryContainer,
                        Offset(x, top + handle + gap),
                        Offset(x, size.height),
                        2.dp.toPx(),
                        StrokeCap.Round,
                    )
                }
            }
            val thumbPx = thumbWidth.toPx()
            drawRoundRect(
                color = scheme.primary.copy(alpha = if (active) 1f else 0.6f),
                topLeft = Offset(size.width - thumbPx, top),
                size = Size(thumbPx, handle),
                cornerRadius = CornerRadius(thumbPx / 2f),
            )
        }

        if (dragging) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(0, (fraction * travel).roundToInt()) }
                    .width(thumbWidth)
                    .height(48.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.UnfoldMore,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = scheme.onPrimary,
                )
            }
        }
    }
}

/** 底部模式胶囊栏中的单项切换定义。 */
data class CpModeBarSegment(
    val active: Boolean,
    val icon: ImageVector,
    val contentDescription: String,
    val onClick: () -> Unit,
)

private val DefaultModeBarHeight = 58.dp

/**
 * Sona 式底部胶囊模式栏：左侧托盘封装多个等宽连通变形段（激活填 `primaryFixed`，圆角 `8dp ↔ 16dp`），
 * 右侧配对一枚独立的同色系圆形主功能按钮（如打开歌词）。
 */
@Composable
fun CpPlayerModeBar(
    segments: List<CpModeBarSegment>,
    trailingIcon: ImageVector,
    trailingContentDescription: String,
    onTrailingClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailingActive: Boolean = false,
    height: Dp = DefaultModeBarHeight,
) {
    val scheme = MaterialTheme.colorScheme
    val barHeight = height.coerceAtLeast(48.dp)
    val scale = barHeight / DefaultModeBarHeight
    val frameInset = 5.dp * scale
    val touchInset = if (barHeight < DefaultModeBarHeight) frameInset else 0.dp
    val outerInset = frameInset - touchInset
    val segmentHeight = barHeight - outerInset * 2
    val edgeRadius = (segmentHeight - touchInset * 2) / 2
    val iconSize = 24.dp * scale
    val trailingInteraction = remember { MutableInteractionSource() }
    val trailingPressed by trailingInteraction.collectIsPressedAsState()
    val trailingLatched = rememberPressLatch(trailingPressed, holdMillis = 120L)
    val trailingCorner by animateDpAsState(
        targetValue = when {
            trailingLatched -> 16.dp * scale
            trailingActive -> 18.dp * scale
            else -> barHeight / 2
        },
        animationSpec = CpMotion.spatialFast(),
        label = "cp-mode-trailing-corner",
    )
    val trailingShape = cp.player.app.ui.theme.rememberCpCornerShape(trailingCorner.coerceAtLeast(0.dp))
    val trailingInnerCorner by animateDpAsState(
        targetValue = when {
            trailingLatched -> 12.dp * scale
            trailingActive -> 14.dp * scale
            else -> (barHeight - frameInset * 2) / 2
        },
        animationSpec = CpMotion.spatialFast(),
        label = "cp-mode-trailing-inner-corner",
    )
    val trailingInnerShape = cp.player.app.ui.theme.rememberCpCornerShape(trailingInnerCorner.coerceAtLeast(0.dp))
    val trailingFill by animateColorAsState(
        targetValue = if (trailingActive) scheme.primaryFixed else scheme.onSurface.copy(alpha = 0.08f),
        animationSpec = CpMotion.effectsFast(),
        label = "cp-mode-trailing-fill",
    )

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp * scale),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (segments.isNotEmpty()) {
            Box(
                Modifier
                    .weight(1f)
                    .background(scheme.surfaceContainerLowest.copy(alpha = 0.72f), CircleShape)
                    .padding(horizontal = frameInset, vertical = outerInset),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(3.dp * scale),
                ) {
                    segments.forEachIndexed { idx, seg ->
                        CpModeSegmentItem(
                            active = seg.active,
                            icon = seg.icon,
                            description = seg.contentDescription,
                            onClick = seg.onClick,
                            modifier = Modifier.weight(1f),
                            activeColor = scheme.primaryFixed,
                            activeContentColor = scheme.onPrimaryFixed,
                            startRadius = if (idx == 0) edgeRadius else null,
                            endRadius = if (idx == segments.lastIndex) edgeRadius else null,
                            height = segmentHeight,
                            verticalInset = touchInset,
                            iconSize = iconSize,
                        )
                    }
                }
            }
        }

        Surface(
            onClick = onTrailingClick,
            interactionSource = trailingInteraction,
            modifier = Modifier
                .size(barHeight)
                .cpPressScale(trailingInteraction, pressedScale = 0.94f),
            shape = trailingShape,
            color = scheme.surfaceContainerLowest.copy(alpha = 0.72f),
            contentColor = if (trailingActive) scheme.onPrimaryFixed else scheme.primary,
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(frameInset)
                    .background(trailingFill, trailingInnerShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(trailingIcon, contentDescription = trailingContentDescription, modifier = Modifier.size(iconSize))
            }
        }
    }
}

@Composable
private fun CpModeSegmentItem(
    active: Boolean,
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier,
    activeColor: Color,
    activeContentColor: Color,
    startRadius: Dp? = null,
    endRadius: Dp? = null,
    height: Dp = 48.dp,
    verticalInset: Dp = 0.dp,
    iconSize: Dp = 24.dp,
) {
    val scale = iconSize / 24.dp
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val latched = rememberPressLatch(pressed, holdMillis = 120L)
    val pillRadius = ((height - verticalInset * 2) / 2).coerceAtLeast(16.dp * scale)
    // M3E 连通按钮组形变语义：选中态翻转成全圆胶囊，按压态弹性收紧内角，静止未选中保持 8dp 咬合内角。
    val innerRadius by animateDpAsState(
        targetValue = when {
            latched -> 12.dp * scale
            active -> pillRadius
            else -> 8.dp * scale
        },
        animationSpec = CpMotion.spatialFast(),
        label = "cp-mode-shape",
    )
    val outerCorner by animateDpAsState(
        targetValue = when {
            latched -> (pillRadius * 0.65f).coerceAtLeast(12.dp * scale)
            else -> pillRadius
        },
        animationSpec = CpMotion.spatialFast(),
        label = "cp-mode-outer-shape",
    )
    val background by animateColorAsState(
        targetValue = if (active) activeColor else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
        animationSpec = CpMotion.effectsFast(),
        label = "cp-mode-color",
    )
    val contentInk by animateColorAsState(
        targetValue = if (active) activeContentColor else MaterialTheme.colorScheme.onSurface,
        animationSpec = CpMotion.effectsFast(),
        label = "cp-mode-ink",
    )
    val resolvedStart = if (startRadius != null) minOf(startRadius, outerCorner) else innerRadius
    val resolvedEnd = if (endRadius != null) minOf(endRadius, outerCorner) else innerRadius
    val shape = cp.player.app.ui.theme.rememberCpCornerShape(
        topStart = resolvedStart.coerceAtLeast(0.dp),
        bottomStart = resolvedStart.coerceAtLeast(0.dp),
        topEnd = resolvedEnd.coerceAtLeast(0.dp),
        bottomEnd = resolvedEnd.coerceAtLeast(0.dp),
    )
    Box(
        modifier
            .height(height.coerceAtLeast(48.dp))
            .cpPressScale(interaction, pressedScale = 0.95f)
            .semantics { stateDescription = description }
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        Surface(
            shape = shape,
            color = background,
            contentColor = contentInk,
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = verticalInset)
                .clip(shape),
        ) {
            Column(
                Modifier.padding(vertical = 8.dp * scale, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(icon, contentDescription = description, modifier = Modifier.size(iconSize))
            }
        }
    }
}

/**
 * 跟随 `HorizontalMultiBrowseCarousel` 实时裁切框宽度排版标题：
 * 当卡片收窄至低于 48dp 时自动渐隐，避免文字被生硬半个字截断。
 */
fun Modifier.cpCarouselCaption(info: CarouselItemDrawInfo): Modifier = layout { measurable, constraints ->
    val left = info.maskRect.left.roundToInt().coerceIn(0, constraints.maxWidth)
    val right = info.maskRect.right.roundToInt().coerceIn(left, constraints.maxWidth)
    val width = (right - left).coerceAtLeast(1)
    val child = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, child.height) {
        child.place(left, 0)
    }
}.graphicsLayer {
    alpha = if (info.maskRect.width >= 48.dp.toPx()) 1f else 0f
}

/**
 * M3E 曲目多边形封面容器：根据 [trackKey]（或指定 [fixedPolygonIndex]）映射到 7 种 `MaterialShapes` 之一，
 * 切歌、换型或播放/暂停切换时自动通过 `Morph` 平滑形变过渡，并内建 [CpBufferingArtwork] 轮廓贴合缓冲流光弧。
 */
@Composable
fun CpTrackMorphArtwork(
    trackKey: String,
    isBuffering: Boolean,
    modifier: Modifier = Modifier,
    fixedPolygonIndex: Int? = null,
    isPlaying: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val activePolygon = remember(trackKey, fixedPolygonIndex) {
        val polygons = CpCoverPolygons
        if (fixedPolygonIndex != null) {
            polygons[fixedPolygonIndex.coerceIn(0, polygons.lastIndex)]
        } else {
            cpArtworkPolygonForKey(trackKey)
        }
    }
    val targetPolygon = if (isPlaying) activePolygon else MaterialShapes.Square
    var fromPolygon by remember { mutableStateOf(targetPolygon) }
    var toPolygon by remember { mutableStateOf(targetPolygon) }
    val progress = remember { Animatable(1f) }
    val morphSpec = CpMotion.spatial<Float>()
    LaunchedEffect(targetPolygon) {
        if (targetPolygon != toPolygon) {
            fromPolygon = toPolygon
            toPolygon = targetPolygon
            progress.snapTo(0f)
            progress.animateTo(1f, morphSpec)
        }
    }
    val playScale by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0.94f,
        animationSpec = CpMotion.spatial(),
        label = "artworkPlayScale",
    )
    val activeMorph = remember(fromPolygon, toPolygon) {
        if (fromPolygon !== toPolygon) Morph(fromPolygon, toPolygon) else null
    }
    val shape = if (activeMorph != null && progress.value < 1f) {
        CpMorphShape(start = toPolygon, morph = activeMorph, progress = progress.value)
    } else {
        CpMorphShape(start = toPolygon)
    }
    CpBufferingArtwork(
        buffering = isBuffering,
        shape = shape,
        bufferingKey = trackKey,
        modifier = modifier.graphicsLayer {
            scaleX = playScale
            scaleY = playScale
        },
        content = content,
    )
}

/**
 * Sona 风格轻量波浪进度条：3dp 纤细波浪轨道 + 无拇指（整条即拖动区）+ 播放状态自适应振幅
 * （[CpWavePeakAmplitude] ↔ 0f）。
 *
 * 相比 [CpSeekBar]（带悬停胶囊抓手与时间气泡），这条更贴合移动端紧凑播放页，
 * 保留底层 `Slider` 完整手势、秒级触感反馈与无障碍语义。
 *
 * ⚠️ 拇指刻意不画：这个选项开启时，用户要的就是一条干净的波浪 —— 4×18dp 的竖条拇指会
 * 正压在波峰上，把起伏截成一段直线。拖动依然整条可用（Slider 的 track 手势覆盖全宽）。
 *
 * ⚠️ 振幅是**相对容器高度**的比例（库的 `amplitude` 语义：1f = 波峰吃掉整个高度），
 * 所以这里不再让库自己按 10dp 定高，而是显式钉到 [CpWaveBarHeight]（16dp）——
 * 与 [CpWavyProgress] 同一容器 + 同一峰值 ⇒ 两处是同一朵浪（±4.8dp）。0.35 那一档实测
 * 太扁（±2.8dp，跟 3dp 笔画糊成直线），库默认 1f 又会把波峰顶出轨道、盖住拇指。
 */
@Composable
fun CpWaveSeekBar(
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    enabled: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    trackKey: Any? = null,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = color.copy(alpha = 0.22f),
    waveAmplitude: Float = CpWavePeakAmplitude,
    onScrubPreview: ((Long?) -> Unit)? = null,
    contentDescription: String = "",
) {
    var seeking by remember(trackKey) { mutableStateOf(false) }
    var preview by remember(trackKey) { mutableFloatStateOf(0f) }
    var lastTickSecond by remember(trackKey) { mutableStateOf(-1L) }
    val held = rememberHeldSeekTarget(positionMs, durationMs, trackKey)
    val haptics = cp.player.app.ui.feedback.LocalCpHaptics.current
    val effectivePos = when {
        held.targetMs >= 0L -> held.targetMs
        else -> positionMs
    }
    val fraction = if (durationMs > 0L) (effectivePos.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val state = rememberSliderState()
    state.value = if (seeking) preview else fraction
    val amplitude by animateFloatAsState(
        targetValue = if (isPlaying && enabled && !seeking) waveAmplitude.coerceIn(0f, 1f) else 0f,
        animationSpec = CpMotion.effects(),
        label = "cp-wave-seek-amp",
    )
    val strokeWidth = with(LocalDensity.current) { 3.dp.toPx() }
    val seekEnabled = enabled && durationMs > 0L
    Slider(
        state = state,
        onValueChange = {
            seeking = true
            preview = it
            if (durationMs > 0L) {
                val previewMs = (it * durationMs).toLong().coerceIn(0L, durationMs)
                onScrubPreview?.invoke(previewMs)
                val sec = previewMs / 1000L
                if (sec != lastTickSecond) {
                    lastTickSecond = sec
                    haptics.perform(cp.player.app.ui.feedback.CpHaptic.Tick)
                }
            }
        },
        onValueChangeFinished = {
            if (seeking && durationMs > 0L) {
                val target = (preview * durationMs).toLong().coerceIn(0L, durationMs)
                haptics.perform(cp.player.app.ui.feedback.CpHaptic.Confirm)
                held.hold(target)
                onSeek(target)
            }
            seeking = false
            lastTickSecond = -1L
            onScrubPreview?.invoke(null)
        },
        enabled = seekEnabled,
        modifier = modifier
            .height(CpSpacing.touchTarget)
            .semantics {
                if (contentDescription.isNotBlank()) this.contentDescription = contentDescription
                stateDescription = formatTimeMs(if (seeking) (preview * durationMs).toLong() else effectivePos)
            },
        // 不画拇指：波浪条本身就是拖动区（Slider 的 track 手势覆盖整条），那根 4×18dp 的
        // 竖条会正好压在波峰上、把「在呼吸」的起伏截断成一截直线。留空 lambda 仍保留
        // Slider 的拇指槽位语义（无障碍 range 信息由进度语义提供），只是不再绘制。
        thumb = {},
        track = { slider ->
            // Slider 的进度语义边界随轨道测量。给手势和读屏完整的 48dp，波形仍保持 16dp。
            Box(Modifier.fillMaxWidth().height(CpSpacing.touchTarget), contentAlignment = Alignment.Center) {
                LinearWavyProgressIndicator(
                    progress = { slider.value },
                    modifier = Modifier.fillMaxWidth().height(CpWaveBarHeight).clearAndSetSemantics { },
                    color = if (seekEnabled) color else color.copy(alpha = 0.45f),
                    trackColor = trackColor,
                    stroke = Stroke(strokeWidth, cap = StrokeCap.Round),
                    trackStroke = Stroke(strokeWidth, cap = StrokeCap.Round),
                    gapSize = 5.dp,
                    stopSize = 0.dp,
                    amplitude = { amplitude },
                    wavelength = 32.dp,
                    waveSpeed = if (isPlaying && seekEnabled && !seeking) 8.dp else 0.dp,
                )
            }
        },
    )
}

/**
 * Sona 风格 M3E 空状态 / 引导卡：88dp `Cookie9Sided` 有机徽章 + 粗体标题 + 说明 + 可选主动作钮。
 */
@Composable
fun CpEmptyState(
    title: String,
    message: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CpShapeBadge(icon = icon, polygon = MaterialShapes.Cookie9Sided, size = 88.dp)
        CpText(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
        CpText(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 3,
        )
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            Button(
                onClick = onAction,
                shapes = ButtonDefaults.shapes(),
            ) {
                CpText(actionLabel)
            }
        }
    }
}

/**
 * Sona 风格「经典 / 表现力（大胆）」播放页双样式图形预览卡，用于设置页直观对比选择。
 */
@Composable
fun CpPlayerStylePreviewPair(
    classicLabel: String,
    boldLabel: String,
    isBoldSelected: Boolean,
    onSelectClassic: () -> Unit,
    onSelectBold: () -> Unit,
    modifier: Modifier = Modifier,
    shapeIndex: Int = 1,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PlayerStylePreviewTile(
            bold = false,
            label = classicLabel,
            selected = !isBoldSelected,
            onClick = onSelectClassic,
            modifier = Modifier.weight(1f),
        )
        PlayerStylePreviewTile(
            bold = true,
            label = boldLabel,
            selected = isBoldSelected,
            onClick = onSelectBold,
            shapeIndex = shapeIndex,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun PlayerStylePreviewTile(
    bold: Boolean,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shapeIndex: Int = 1,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = if (selected) scheme.secondaryContainer else scheme.surfaceContainerHigh,
        contentColor = if (selected) scheme.onSecondaryContainer else scheme.onSurface,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.fillMaxWidth().height(92.dp)) {
                if (bold) {
                    CpText(
                        text = "CP\nPLAYER",
                        modifier = Modifier.align(Alignment.TopStart),
                        color = scheme.primary,
                        style = MaterialTheme.typography.titleLarge.copy(
                            lineHeight = 25.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        maxLines = 2,
                    )
                    val polygons = CpCoverPolygons
                    val polygon = polygons[shapeIndex.coerceIn(0, polygons.lastIndex)]
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .offset(x = (-12).dp, y = (-2).dp)
                            .size(54.dp)
                            .clip(remember(polygon) { CpMorphShape(polygon) })
                            .background(scheme.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = scheme.onPrimary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier.align(Alignment.TopStart),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        CpText(
                            text = "CPPlayer",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = scheme.primary,
                            maxLines = 1,
                        )
                        CpText(
                            text = "Now Playing",
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .size(46.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(scheme.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = scheme.onPrimary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
            CpText(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

/**
 * 7 种官方 `MaterialShapes` 花型单选网格，用于「固定封面形状」个性化挑选。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CpCoverShapeGrid(
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val polygons = CpCoverPolygons
    FlowRow(
        modifier = modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        polygons.forEachIndexed { index, polygon ->
            val isSelected = selectedIndex == index
            FilledTonalIconButton(
                onClick = { onSelect(index) },
                modifier = Modifier
                    .size(48.dp)
                    .semantics {
                        role = Role.RadioButton
                        selected = isSelected
                    },
                shape = remember(polygon) { CpMorphShape(polygon) },
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            ) {
                Icon(
                    imageVector = if (isSelected) Icons.Rounded.Check else Icons.Rounded.MusicNote,
                    contentDescription = "${index + 1}",
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
