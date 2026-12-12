package cp.player.app.ui.component

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * 圆角星形：[sides] 个尖角包着圆弧面的旋钮轮廓（均衡器推子钮）。
 *
 * 轮廓用极坐标 `r * (1 + curve * cos(sides * t))` 生成：尖角由余弦决定，
 * [curve] 越大星芒越深、越小越接近圆。按最小边长绘制，宽高不等时取正方形描绘，
 * 避免被拉成椭圆星。
 *
 * 均衡器推子用它作拖动钮：钮随增益转一圈，旋转角即数值本身（-12dB→0°、0dB→180°、
 * +12dB→360°），手不离开推子也能读数 — 普通圆钮转多转少看不出来。
 */
class RoundedStarShape(
    private val sides: Int,
    private val curve: Double = 0.1,
    private val rotationDegrees: Float = 0f,
) : Shape {

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val half = min(size.width, size.height) / 2f
        val centerX = size.width / 2f
        val centerY = size.height / 2f
        val rotationRad = rotationDegrees.toDouble() * PI / 180.0
        val steps = 128
        val path = Path()
        var first = true
        for (index in 0 until steps) {
            val t = (index.toDouble() / steps) * 2.0 * PI
            val radius = half * (1.0 + curve * cos(sides * t))
            val angle = t - rotationRad
            val x = (centerX + radius * cos(angle)).toFloat()
            val y = (centerY + radius * sin(angle)).toFloat()
            if (first) {
                path.moveTo(x, y)
                first = false
            } else {
                path.lineTo(x, y)
            }
        }
        path.close()
        return Outline.Generic(path)
    }
}
