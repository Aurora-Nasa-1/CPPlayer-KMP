package cp.player.core.playback

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 淡入淡出音量曲线纯函数计算（与调度层 [FadeRunner] 解耦以便单测）。
 *
 * ⚠️ [ratio] 为归一化进度 `0..1`（用于 `[from, to]` 区间插值），
 * [fadeIn] / [fadeOut] 为从满音量到静音的包络，不可在任意起止音量间混用。
 */
object FadeCurve {

    /** 曲线类型：单播放器默认用 [EXPONENTIAL_ISH]（幂函数，听感自然），[EQUAL_POWER] 用于双轨交叉淡入淡出。 */
    enum class Curve {
        LINEAR,
        EQUAL_POWER,
        EXPONENTIAL_ISH,
    }

    /** 本仓单播放器淡入淡出采用的曲线。 */
    val DEFAULT = Curve.EXPONENTIAL_ISH

    /**
     * **进度比例**：给定归一化时间 `[0,1]`，返回"过渡完成了多少" `[0,1]`。
     *
     * 这是唯一驱动插值的函数 —— 淡入淡出**共用**它（两个方向的形状本就是对偶的：
     * 淡入是"由慢到快地接近目标"，淡出就是反过来）。
     *
     * @param progress 归一化时间进度，越界会被钳制。
     */
    fun ratio(progress: Float, curve: Curve = DEFAULT): Float {
        val p = progress.coerceIn(0f, 1f)
        return when (curve) {
            // 线性：比例就等于时间。
            Curve.LINEAR -> p
            // 等功率：用 sin 的 1/4 周期当进度形状。
            // ⚠️ 注意这里返回的是 `sin(p·π/2)`，**不是**等功率音量包络本身 ——
            // 两者在这个方向上数值一致（因为起点 0、终点 1），
            // 但语义不同：这个是进度，见下面的 fadeOut 才是包络。
            Curve.EQUAL_POWER -> sin(p * (PI / 2)).toFloat()
            // 0.8 次幂：pow(0.5, 0.8) = 0.574 —— 比线性略快抬起来，
            // 小声时更快可闻，符合"淡入要趁早听出来"的直觉。
            Curve.EXPONENTIAL_ISH -> powApprox(p, 0.8f)
        }
    }

    /**
     * 淡入的**音量包络**：进度 `0 → 1` 时音量 `0 → 1`。
     *
     * 与 [ratio] 数值相同（两者都是 0→1 递增），保留独立名字是为了让
     * "从满淡到零"这类标准场景的调用点读起来是音量语义而不是进度语义。
     */
    fun fadeIn(progress: Float, curve: Curve = DEFAULT): Float = ratio(progress, curve)

    /**
     * 淡出的**音量包络**：进度 `0 → 1` 时音量 `1 → 0`。
     *
     * ⚠️ 参数语义是**进度**而不是音量：`0` = 刚开始淡出（音量仍为满），
     * `1` = 淡出结束（音量 0）。把两者搞反是这个功能最容易出的错，
     * 也是唯一值得单测钉死的地方。
     *
     * ⚠️ 返回值是**归一化音量**，不是可以直接拿去插值的比例 ——
     * 在 `[from, to]` 端点不标准时必须用 [ratio]，理由见本类的 KDoc。
     */
    fun fadeOut(progress: Float, curve: Curve = DEFAULT): Float {
        val p = progress.coerceIn(0f, 1f)
        return when (curve) {
            Curve.LINEAR -> 1f - p
            // 等功率的"淡出"是 cos 那一支（与 sin 互补，功率恒定）。
            Curve.EQUAL_POWER -> cos(p * (PI / 2)).toFloat()
            // 1.5 次幂：pow(0.5, 1.5) = 0.354，比线性掉得慢（尾部更缓），
            // 听感上「渐弱」而不是「被掐掉」。
            Curve.EXPONENTIAL_ISH -> powApprox(1f - p, 1.5f)
        }
    }

    /**
     * `x^exponent`（`x ∈ [0,1]`）的近似实现。
     *
     * 为什么不用 `kotlin.math.pow`：`Float.pow(Float)` 在 **commonMain 里不可用**
     * （它是 JVM/JS 等平台各自的扩展，Kotlin 没有把它放进公共库）。
     * 而这个函数的定义域很窄（`[0,1]` 且指数固定为 0.8 / 1.5），
     * 用 `exp(ln(x) * e)` 的等价变形即可，代价可忽略（每条斜坡只算几十次）。
     */
    private fun powApprox(x: Float, exponent: Float): Float {
        if (x <= 0f) return 0f
        if (x >= 1f) return 1f
        // exp(ln(x) * e)：用 Double 算避免中间精度损失，结果再回 Float。
        val v = kotlin.math.exp(kotlin.math.ln(x.toDouble()) * exponent.toDouble())
        return v.toFloat().coerceIn(0f, 1f)
    }
}
