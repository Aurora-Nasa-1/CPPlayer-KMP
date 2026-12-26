// ⚠️ 必须 opt-in：8 参数版 `Shapes` 构造器带 `@ExperimentalMaterial3ExpressiveApi`
// （5 参数的老构造器不带）。**文件级 opt-in 比逐个属性标注更稳** ——
// 后面再往这个文件加形状令牌时不会又踩一次。
@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package cp.player.app.ui.theme

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

// Material 3 Expressive 形状刻度。
//
// ⚠️ 这里的值是 material3 1.11.0-alpha07 的**官方令牌真值**，取自
// `androidx.compose.material3.tokens.ShapeTokens` 的 <clinit>（javap 读出）。
// **不要凭记忆或对照文档改** —— 令牌值随版本漂，文档与实现偶有出入。
//
// ⚠️ 必须用 **8 参数**构造。1.11 起 `Shapes` 新增了 largeIncreased /
// extraLargeIncreased / extraExtraLarge 三槽；只填 5 个会让这三个走默认值，
// 与自定义刻度混用 ⇒ 同一个界面上出现两套圆角体系。
//
// 历史教训：本文件曾写成 8/12/16/24/32 —— 整条刻度被 +4dp 平移、large 额外 +8dp，
// 结果 25 处 `MaterialTheme.shapes.*` 集体偏圆（14 处卡片取 extraLarge = 32 而非 28）。
// 「更圆」不等于「更 Expressive」：表达性来自形状**变化**（按压变形、选中态切换），
// 不是把静态圆角一路加大。

/** 平滑圆角（超椭圆连续曲率）默认指数：4 接近 iOS / PixelPlayer squircle 手感，2 退化为普通圆弧。 */
const val DefaultCornerSmoothness: Float = 4f

/** 全局是否启用平滑圆角（由设置项 `smooth_corners` 驱动，在 `CpTheme` 注入）。 */
val LocalSmoothCornersEnabled = staticCompositionLocalOf { true }

/**
 * 支持四角独立半径的连续圆角（squircle）形状，继承 [CornerBasedShape] 以便直接装入
 * `MaterialTheme.shapes`、响应 `.copy(...)` 与 `LayoutDirection.Rtl`。
 *
 * - 当某角半径趋近 `min(w, h) / 2`（如播放键胶囊、播放中旋转/圆形缩略图）时，
 *   用 smoothstep 将该角的超椭圆指数从 [smoothness] 平滑收敛到 `2.0`，避免正圆/胶囊
 *   变成方形感过强的 squircle，同时保证半径动画过程中无跳变。
 * - 纯 Compose [Path] 实现，commonMain / 桌面 / Android 通用。
 */
class SmoothCornerShape(
    topStart: CornerSize,
    topEnd: CornerSize,
    bottomEnd: CornerSize,
    bottomStart: CornerSize,
    val smoothness: Float = DefaultCornerSmoothness,
) : CornerBasedShape(topStart, topEnd, bottomEnd, bottomStart) {

    constructor(
        size: Dp,
        smoothness: Float = DefaultCornerSmoothness,
    ) : this(
        topStart = CornerSize(size),
        topEnd = CornerSize(size),
        bottomEnd = CornerSize(size),
        bottomStart = CornerSize(size),
        smoothness = smoothness,
    )

    constructor(
        topStart: Dp = 0.dp,
        topEnd: Dp = 0.dp,
        bottomEnd: Dp = 0.dp,
        bottomStart: Dp = 0.dp,
        smoothness: Float = DefaultCornerSmoothness,
    ) : this(
        topStart = CornerSize(topStart),
        topEnd = CornerSize(topEnd),
        bottomEnd = CornerSize(bottomEnd),
        bottomStart = CornerSize(bottomStart),
        smoothness = smoothness,
    )

    override fun copy(
        topStart: CornerSize,
        topEnd: CornerSize,
        bottomEnd: CornerSize,
        bottomStart: CornerSize,
    ): CornerBasedShape = SmoothCornerShape(
        topStart = topStart,
        topEnd = topEnd,
        bottomEnd = bottomEnd,
        bottomStart = bottomStart,
        smoothness = smoothness,
    )

    override fun createOutline(
        size: Size,
        topStart: Float,
        topEnd: Float,
        bottomEnd: Float,
        bottomStart: Float,
        layoutDirection: LayoutDirection,
    ): Outline {
        val w = size.width
        val h = size.height
        val isLtr = layoutDirection == LayoutDirection.Ltr
        val tl = if (isLtr) topStart else topEnd
        val tr = if (isLtr) topEnd else topStart
        val br = if (isLtr) bottomEnd else bottomStart
        val bl = if (isLtr) bottomStart else bottomEnd

        if (tl <= 0.5f && tr <= 0.5f && br <= 0.5f && bl <= 0.5f) {
            return Outline.Rectangle(Rect(0f, 0f, w, h))
        }

        val halfMin = (minOf(w, h) / 2f).coerceAtLeast(1f)
        val baseN = smoothness.coerceAtLeast(2f).toDouble()

        fun effectiveExponent(r: Float): Double {
            if (r <= 0.5f || baseN <= 2.02) return 2.0
            val ratio = (r / halfMin).coerceIn(0f, 1f)
            val t = ((ratio - 0.72f) / 0.28f).coerceIn(0f, 1f)
            val blend = (t * t * (3f - 2f * t)).toDouble()
            return baseN + (2.0 - baseN) * blend
        }

        val nTl = effectiveExponent(tl)
        val nTr = effectiveExponent(tr)
        val nBr = effectiveExponent(br)
        val nBl = effectiveExponent(bl)

        // 当四角都已退化为普通圆弧（如纯胶囊/正圆）时直接走原生 Outline.Rounded。
        val allCircular =
            (tl <= 0.5f || nTl <= 2.02) &&
                (tr <= 0.5f || nTr <= 2.02) &&
                (br <= 0.5f || nBr <= 2.02) &&
                (bl <= 0.5f || nBl <= 2.02)
        if (allCircular) {
            return Outline.Rounded(
                RoundRect(
                    left = 0f,
                    top = 0f,
                    right = w,
                    bottom = h,
                    topLeftCornerRadius = CornerRadius(tl, tl),
                    topRightCornerRadius = CornerRadius(tr, tr),
                    bottomRightCornerRadius = CornerRadius(br, br),
                    bottomLeftCornerRadius = CornerRadius(bl, bl),
                ),
            )
        }

        val path = Path()
        var started = false

        fun appendCorner(
            cx: Float,
            cy: Float,
            r: Float,
            sharpX: Float,
            sharpY: Float,
            a0: Double,
            a1: Double,
            n: Double,
        ) {
            if (r <= 0.5f) {
                if (!started) {
                    path.moveTo(sharpX, sharpY)
                    started = true
                } else {
                    path.lineTo(sharpX, sharpY)
                }
                return
            }
            val rd = r.toDouble()
            val cxd = cx.toDouble()
            val cyd = cy.toDouble()
            val e = 2.0 / n
            val steps = (r * 0.6f).roundToInt().coerceIn(8, 24)
            for (i in 0..steps) {
                val theta = a0 + (a1 - a0) * (i / steps.toDouble())
                val c = cos(theta)
                val s = sin(theta)
                val x = (cxd + rd * sign(c) * abs(c).pow(e)).toFloat()
                val y = (cyd + rd * sign(s) * abs(s).pow(e)).toFloat()
                if (!started) {
                    path.moveTo(x, y)
                    started = true
                } else {
                    path.lineTo(x, y)
                }
            }
        }

        appendCorner(tl, tl, tl, 0f, 0f, PI, 1.5 * PI, nTl)
        appendCorner(w - tr, tr, tr, w, 0f, 1.5 * PI, 2.0 * PI, nTr)
        appendCorner(w - br, h - br, br, w, h, 0.0, 0.5 * PI, nBr)
        appendCorner(bl, h - bl, bl, 0f, h, 0.5 * PI, PI, nBl)
        path.close()
        return Outline.Generic(path)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SmoothCornerShape) return false
        return topStart == other.topStart &&
            topEnd == other.topEnd &&
            bottomEnd == other.bottomEnd &&
            bottomStart == other.bottomStart &&
            smoothness == other.smoothness
    }

    override fun hashCode(): Int {
        var result = topStart.hashCode()
        result = 31 * result + topEnd.hashCode()
        result = 31 * result + bottomEnd.hashCode()
        result = 31 * result + bottomStart.hashCode()
        result = 31 * result + smoothness.hashCode()
        return result
    }

    override fun toString(): String =
        "SmoothCornerShape(topStart=$topStart, topEnd=$topEnd, bottomEnd=$bottomEnd, bottomStart=$bottomStart, smoothness=$smoothness)"
}

/**
 * 形状槽位与 M3E 规范的对照（便于改版式时查）：
 *
 * | 槽位 | 值 | 典型用途 |
 * |------|-----|---------|
 * | [Shapes.extraSmall] | 4dp | 分组列表的**行**（静止态）、缩略图角标 |
 * | [Shapes.small] | 8dp | 行内小图标底、紧凑标签 |
 * | [Shapes.medium] | 12dp | 卡片内嵌块、列表缩略图 |
 * | [Shapes.large] | 16dp | 分组容器、次级卡片、按钮按下态 |
 * | [Shapes.largeIncreased] | 20dp | 大尺寸按钮、中等浮层 |
 * | [Shapes.extraLarge] | 28dp | **主卡片 / 封面容器**（最常用的一档） |
 * | [Shapes.extraLargeIncreased] | 32dp | 底部弹窗、大面积浮层 |
 * | [Shapes.extraExtraLarge] | 48dp | 全屏容器、英雄区 |
 */
val AppShapes: Shapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(28.dp),
    largeIncreased = RoundedCornerShape(20.dp),
    extraLargeIncreased = RoundedCornerShape(32.dp),
    extraExtraLarge = RoundedCornerShape(48.dp),
)

/** 与 [AppShapes] 刻度完全一致的平滑圆角版 `Shapes`（`smooth_corners` 开启时注入）。 */
val SmoothAppShapes: Shapes = Shapes(
    extraSmall = SmoothCornerShape(4.dp),
    small = SmoothCornerShape(8.dp),
    medium = SmoothCornerShape(12.dp),
    large = SmoothCornerShape(16.dp),
    extraLarge = SmoothCornerShape(28.dp),
    largeIncreased = SmoothCornerShape(20.dp),
    extraLargeIncreased = SmoothCornerShape(32.dp),
    extraExtraLarge = SmoothCornerShape(48.dp),
)

/** 非 Composable 场景按开关构建统一圆角形状。 */
fun cpCornerShape(
    size: Dp,
    smooth: Boolean,
    smoothness: Float = DefaultCornerSmoothness,
): CornerBasedShape =
    if (smooth) SmoothCornerShape(size, smoothness) else RoundedCornerShape(size)

/** 非 Composable 场景按开关构建四角独立圆角形状。 */
fun cpCornerShape(
    topStart: Dp = 0.dp,
    topEnd: Dp = 0.dp,
    bottomEnd: Dp = 0.dp,
    bottomStart: Dp = 0.dp,
    smooth: Boolean,
    smoothness: Float = DefaultCornerSmoothness,
): CornerBasedShape =
    if (smooth) {
        SmoothCornerShape(topStart, topEnd, bottomEnd, bottomStart, smoothness)
    } else {
        RoundedCornerShape(topStart, topEnd, bottomEnd, bottomStart)
    }

/** 跟随全局平滑圆角开关的等半径圆角形状（无 remember，适合轻量静态调用）。 */
@Composable
@ReadOnlyComposable
fun cpCornerShape(
    size: Dp,
    smoothness: Float = DefaultCornerSmoothness,
): CornerBasedShape = cpCornerShape(size, LocalSmoothCornersEnabled.current, smoothness)

/** 跟随全局平滑圆角开关的四角独立圆角形状（无 remember）。 */
@Composable
@ReadOnlyComposable
fun cpCornerShape(
    topStart: Dp = 0.dp,
    topEnd: Dp = 0.dp,
    bottomEnd: Dp = 0.dp,
    bottomStart: Dp = 0.dp,
    smoothness: Float = DefaultCornerSmoothness,
): CornerBasedShape = cpCornerShape(
    topStart = topStart,
    topEnd = topEnd,
    bottomEnd = bottomEnd,
    bottomStart = bottomStart,
    smooth = LocalSmoothCornersEnabled.current,
    smoothness = smoothness,
)

/** 跟随全局平滑圆角开关并缓存实例的等半径圆角形状。 */
@Composable
fun rememberCpCornerShape(
    size: Dp,
    smoothness: Float = DefaultCornerSmoothness,
): CornerBasedShape {
    val smooth = LocalSmoothCornersEnabled.current
    return remember(size, smooth, smoothness) { cpCornerShape(size, smooth, smoothness) }
}

/** 跟随全局平滑圆角开关并缓存实例的四角独立圆角形状。 */
@Composable
fun rememberCpCornerShape(
    topStart: Dp = 0.dp,
    topEnd: Dp = 0.dp,
    bottomEnd: Dp = 0.dp,
    bottomStart: Dp = 0.dp,
    smoothness: Float = DefaultCornerSmoothness,
): CornerBasedShape {
    val smooth = LocalSmoothCornersEnabled.current
    return remember(topStart, topEnd, bottomEnd, bottomStart, smooth, smoothness) {
        cpCornerShape(topStart, topEnd, bottomEnd, bottomStart, smooth, smoothness)
    }
}

/**
 * 少数**必须写死**的非常规形状。
 *
 * 这里**只放 `MaterialTheme.shapes` 表达不了的形状**（百分比圆角、单边圆角）。
 * 凡是「圆角方形容器」一律取 `MaterialTheme.shapes.*` —— 曾经这里另起了一套
 * `CpShapes.sheet = 32dp`，与 `shapes.extraLarge` 数值撞车却各自独立，
 * 改刻度时只改一边就会不一致。
 */
object CpShapes {

    /** 胶囊 / 圆形：百分比圆角，`MaterialTheme.shapes` 无法表达。 */
    val full = RoundedCornerShape(percent = 50)

    /**
     * 底部弹窗：只圆上方两角，取 32dp（= `shapes.extraLargeIncreased`）。
     *
     * 弹窗比卡片"更大"，用更大的一档是刻意的层级表达，不是随手写的数。
     * Composable 调用点请优先用 [sheetShape]（会跟随平滑圆角开关）。
     */
    val sheet = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)

    private val smoothSheet = SmoothCornerShape(topStart = 32.dp, topEnd = 32.dp)

    /** 跟随全局平滑圆角开关的底部弹窗形状（上两角 32dp）。 */
    @Composable
    @ReadOnlyComposable
    fun sheetShape(): CornerBasedShape =
        if (LocalSmoothCornersEnabled.current) smoothSheet else sheet

    /**
     * 迷你播放器：贴底悬浮，**上圆下略方**。
     *
     * 不对称是刻意的：它贴在内容底部、与屏幕边缘相接，四角全圆会显得"浮在半空"。
     * 上角 28dp 与主卡片（`shapes.extraLarge`）一致，下角 16dp 收一档。
     */
    val miniPlayer = RoundedCornerShape(
        topStart = 28.dp,
        topEnd = 28.dp,
        bottomStart = 16.dp,
        bottomEnd = 16.dp,
    )
}

