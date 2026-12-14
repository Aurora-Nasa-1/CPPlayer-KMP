package cp.player.app.ui.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.LocalPureBlack

/**
 * 窗口级「流体玻璃」效果是否处于激活状态。
 *
 * 仅当自定义界面背景已启用、图片已就绪且用户在外观设置中开启「控件流体玻璃透明」时为 true。
 */
internal val LocalLiquidGlassEnabled = compositionLocalOf { false }

/**
 * 已预模糊的根壁纸图层（与窗口同尺寸，原点在窗口 `(0, 0)`）。
 *
 * 所有页面内卡片、按钮、设置行直接按自身在根坐标系中的偏移裁剪并贴图，
 * 无需每张卡片单独执行高斯模糊，滚动时保持 O(1) 绘制开销。
 */
internal val LocalLiquidWallpaperBackdrop = compositionLocalOf<GraphicsLayer?> { null }

/**
 * 实时页面内容场景图层（用于悬浮在页面之上的标题栏、导航栏、MiniPlayer、FAB）。
 */
@Stable
internal class LiquidSceneBackdrop(
    val blurredLayer: GraphicsLayer,
    originProvider: () -> Offset,
) {
    private val originFn = originProvider
    val originInRoot: Offset get() = originFn()

    /**
     * 防止在录制 / 回放 `sourceLayer` 期间嵌套绘制 `blurredLayer`。
     *
     * ⚠️ 这个窗口必须覆盖**整段** `drawWithContent`（录制 + 播 blurRecord + 回放），
     * 不能只包住 `sourceLayer.record {}`：子树里带 `.graphicsLayer {}` / `Surface` 阴影
     * / `Modifier.clip` 的控件，其图层内容是**延迟录制**的（等到自己那层被光栅化时才录），
     * 那个时刻可能落在 `sourceLayer.record` 之外。守卫只覆盖录制期时，底栏图层里就会
     * 真录进一次 `drawLayer(blurredLayer)`，于是
     * `blurred → source → 底栏层 → blurred` 成环，Skia 回放时无限递归、
     * 在原生层爆栈（`EXCEPTION_STACK_OVERFLOW 0xc00000fd`，拿不到任何 Kotlin 栈）。
     */
    internal var isRecording: Boolean = false
    internal var hasRecorded: Boolean = false
}

internal val LocalLiquidSceneBackdrop = compositionLocalOf<LiquidSceneBackdrop?> { null }

/**
 * 定位完即删，不要留在主干。
 *
 * 为什么不直接量「整帧」：Skia 的 `record {}` 只是录 picture，真正的光栅化/模糊可能延到
 * `drawLayer` 甚至本帧末尾才发生，所以录制与回放必须分开记账，否则会把成本记到错的槽位。
 * 每 [ReportEveryDraws] 次页面绘制打一行（`draws=` 是这期间的绘制次数，除以它才是每秒帧数）。
 */
internal enum class LiquidGlassPreset(
    val blurDp: Dp,
    val lightTintAlpha: Float,
    val darkTintAlpha: Float,
    val pureBlackTintAlpha: Float,
    val lightTopRimAlpha: Float,
    val darkTopRimAlpha: Float,
    val lightBottomRimAlpha: Float,
    val darkBottomRimAlpha: Float,
    val sheenAlpha: Float,
) {
    /** 标题栏、侧栏、底栏、吸顶顶栏等外壳导航区域 */
    Chrome(
        blurDp = 24.dp,
        lightTintAlpha = 0.56f,
        darkTintAlpha = 0.50f,
        pureBlackTintAlpha = 0.62f,
        lightTopRimAlpha = 0.45f,
        darkTopRimAlpha = 0.14f,
        lightBottomRimAlpha = 0.16f,
        darkBottomRimAlpha = 0.06f,
        sheenAlpha = 0.08f,
    ),

    /** 页面内容卡片、分组块、列表项 */
    Card(
        blurDp = 20.dp,
        lightTintAlpha = 0.58f,
        darkTintAlpha = 0.48f,
        pureBlackTintAlpha = 0.58f,
        lightTopRimAlpha = 0.58f,
        darkTopRimAlpha = 0.18f,
        lightBottomRimAlpha = 0.14f,
        darkBottomRimAlpha = 0.05f,
        sheenAlpha = 0.10f,
    ),

    /** 悬浮播放条、操作胶囊、弹窗、按钮等高浮起控件 */
    Floating(
        blurDp = 26.dp,
        lightTintAlpha = 0.68f,
        darkTintAlpha = 0.58f,
        pureBlackTintAlpha = 0.68f,
        lightTopRimAlpha = 0.68f,
        darkTopRimAlpha = 0.24f,
        lightBottomRimAlpha = 0.20f,
        darkBottomRimAlpha = 0.08f,
        sheenAlpha = 0.14f,
    ),
}

/**
 * 预模糊根壁纸图层并向子树提供 [LocalLiquidWallpaperBackdrop]，
 * 供所有卡片/按钮以 O(1) 开销采样壁纸磨砂底。
 */
@Composable
internal fun ProvideLiquidWallpaperBackdrop(
    enabled: Boolean,
    resolvedBg: ResolvedCustomBackground?,
    pageSurface: Color,
    content: @Composable () -> Unit,
) {
    val wallpaperLayer = if (enabled) rememberGraphicsLayer() else null
    val frostedBg = remember(resolvedBg, enabled) {
        if (!enabled || resolvedBg == null) {
            null
        } else {
            resolvedBg.copy(blurFraction = maxOf(resolvedBg.blurFraction, 0.72f))
        }
    }
    if (frostedBg != null && wallpaperLayer != null) {
        Box(
            Modifier
                .fillMaxSize()
                .drawWithContent {
                    if (size.isEmpty()) return@drawWithContent
                    wallpaperLayer.record {
                        this@drawWithContent.drawContent()
                    }
                },
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .cpCustomInterfaceBackground(frostedBg, pageSurface),
            )
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(
        LocalLiquidWallpaperBackdrop provides wallpaperLayer,
        content = content,
    )
}

/**
 * 记录可滚动页面内容到实时场景图层，供悬浮在其上的 Chrome / MiniPlayer 采样模糊。
 */
@Composable
internal fun ProvideLiquidSceneBackdrop(
    enabled: Boolean,
    blurDp: Dp = 22.dp,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    if (!enabled) {
        content(modifier)
        return
    }
    val density = LocalDensity.current
    val blurPx = with(density) { blurDp.toPx() }.coerceAtLeast(1f)
    val sourceLayer = rememberGraphicsLayer()
    val blurredLayer = rememberGraphicsLayer()
    remember(blurredLayer, blurPx) {
        blurredLayer.renderEffect = BlurEffect(blurPx, blurPx, TileMode.Clamp)
    }
    var originInRoot by remember { mutableStateOf(Offset.Zero) }
    val backdrop = remember(blurredLayer) {
        LiquidSceneBackdrop(blurredLayer = blurredLayer) { originInRoot }
    }

    val recordModifier = modifier
        .onGloballyPositioned { coords ->
            if (coords.isAttached) {
                originInRoot = coords.positionInRoot()
            }
        }
        .drawWithContent {
            if (size.isEmpty()) {
                drawContent()
                return@drawWithContent
            }
            // 守卫覆盖「录制源图层 → 录模糊层 → 回放」全程：子树里带 .graphicsLayer{} /
            // Surface 阴影 / clip 的控件是延迟录制的，落在 sourceLayer.record 之外，
            // 只护住录制期会让 blurred → source → chrome 层 → blurred 成环并在 Skia
            // 原生层无限递归（EXCEPTION_STACK_OVERFLOW）。详见 LiquidSceneBackdrop.isRecording。
            backdrop.isRecording = true
            try {
                sourceLayer.record {
                    this@drawWithContent.drawContent()
                }

                blurredLayer.record {
                    drawLayer(sourceLayer)
                }

                backdrop.hasRecorded = true
                drawLayer(sourceLayer)
            } finally {
                backdrop.isRecording = false
            }
        }

    androidx.compose.runtime.CompositionLocalProvider(
        LocalLiquidSceneBackdrop provides backdrop,
    ) {
        content(recordModifier)
    }
}

/**
 * 流体玻璃顶部高光渐变边框（浅色下呈现清亮白边，深色下呈现柔和折射边）。
 */
@Composable
internal fun rememberLiquidGlassBorder(
    preset: LiquidGlassPreset = LiquidGlassPreset.Card,
): BorderStroke {
    val isDark = LocalIsDarkTheme.current
    val outline = MaterialTheme.colorScheme.outlineVariant
    val brush = remember(preset, isDark, outline) {
        val topAlpha = if (isDark) preset.darkTopRimAlpha else preset.lightTopRimAlpha
        val bottomAlpha = if (isDark) preset.darkBottomRimAlpha else preset.lightBottomRimAlpha
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = topAlpha),
                outline.copy(alpha = bottomAlpha),
            ),
        )
    }
    return remember(brush) { BorderStroke(1.dp, brush) }
}

/**
 * 为任意容器/控件施加「流体玻璃」背景：
 * 1. 采样窗口根部预模糊壁纸（若 [includeScene] 为真且存在场景图层，叠加实时模糊底层内容）
 * 2. 叠加主题半透明着墨底色（保持对比度与可读性）
 * 3. 叠加左上→右下的微弱玻璃反光光泽
 *
 * 未开启流体玻璃时退化为无操作（由外层原有底色接管）。
 */
internal fun Modifier.cpLiquidGlass(
    preset: LiquidGlassPreset = LiquidGlassPreset.Card,
    shape: Shape? = null,
    tintColor: Color? = null,
    includeScene: Boolean = false,
    enabled: Boolean = true,
    sheenEnabled: Boolean = true,
): Modifier = composed {
    if (!enabled || !LocalLiquidGlassEnabled.current) {
        return@composed this
    }
    val wallpaperLayer = LocalLiquidWallpaperBackdrop.current
    val sceneBackdrop = if (includeScene) LocalLiquidSceneBackdrop.current else null
    if (wallpaperLayer == null && sceneBackdrop == null) {
        return@composed this
    }

    val isDark = LocalIsDarkTheme.current
    val pureBlack = LocalPureBlack.current
    val baseTint = tintColor ?: when (preset) {
        LiquidGlassPreset.Chrome -> MaterialTheme.colorScheme.surfaceContainerLow
        LiquidGlassPreset.Card -> if (isDark) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        }
        LiquidGlassPreset.Floating -> if (isDark) {
            MaterialTheme.colorScheme.surfaceContainerHighest
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        }
    }
    val tintAlpha = when {
        pureBlack -> preset.pureBlackTintAlpha
        isDark -> preset.darkTintAlpha
        else -> preset.lightTintAlpha
    }
    val resolvedTint = baseTint.copy(alpha = tintAlpha)
    val sheenStart = Color.White.copy(alpha = if (isDark) preset.sheenAlpha * 0.55f else preset.sheenAlpha)
    val sheenEnd = Color.Transparent

    var offsetInRoot by remember { mutableStateOf(Offset.Zero) }
    val clipped = if (shape != null) this.clip(shape) else this

    clipped
        .onGloballyPositioned { coords ->
            if (coords.isAttached) {
                offsetInRoot = coords.positionInRoot()
            }
        }
        .drawBehind {
            if (size.isEmpty()) return@drawBehind
            clipRect {
                if (wallpaperLayer != null) {
                    translate(left = -offsetInRoot.x, top = -offsetInRoot.y) {
                        drawLayer(wallpaperLayer)
                    }
                }
                if (sceneBackdrop != null && sceneBackdrop.hasRecorded && !sceneBackdrop.isRecording) {
                    val sceneOrigin = sceneBackdrop.originInRoot
                    translate(
                        left = sceneOrigin.x - offsetInRoot.x,
                        top = sceneOrigin.y - offsetInRoot.y,
                    ) {
                        drawLayer(sceneBackdrop.blurredLayer)
                    }
                }
            }
            drawRect(color = resolvedTint)
            // 高光是左上→右下的白色渐变；需要纯底色的容器（如新底栏）单点关掉，
            // 否则本体顶边会浮一层偏白过渡。默认开，不影响其余玻璃组件。
            if (sheenEnabled) {
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(sheenStart, sheenEnd),
                        start = Offset.Zero,
                        end = Offset(size.width * 0.85f, size.height * 0.85f),
                    ),
                )
            }
        }
}

