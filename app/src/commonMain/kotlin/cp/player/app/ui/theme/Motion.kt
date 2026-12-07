package cp.player.app.ui.theme

import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt

/**
 * M3 Expressive 动效令牌。
 *
 * **为什么需要这一层**：`MotionScheme` 把动画分成两组，语义完全不同，混用就会「看着不对」——
 *
 * - **spatial**（位移 / 缩放 / 尺寸）：可以带**回弹**，这正是 Expressive 观感的主要来源。
 * - **effects**（颜色 / 透明度）：**绝不能回弹**，否则淡入淡出会看到颜色来回抖。
 *
 * 直接在各调用点手写 `spring(dampingRatio = …)` 时，很容易把回弹顺手用到淡出上；
 * 统一从这里取，就不会混。三档速度（fast / default / slow）分别对应
 * 「小控件即时反馈」/「常规状态切换」/「整页级转场」。
 *
 * ⚠️ 这些 spec 由 `MaterialExpressiveTheme` 注入（见 [CpTheme]）。默认 [MotionScheme.expressive]
 * 的弹簧刚度偏软（defaultSpatial stiffness=380、slow=200、fast damping=0.6），在全站按钮、
 * 切页与列表反馈上容易显得发钝拖尾；本应用使用 [CpMotion.motionScheme] 在保留 M3E 轻弹性
 * 质感的同时显著提高刚度，让交互起落更跟手。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
object CpMotion {

    /**
     * 播放页展开 / 收起的**基准节拍**（毫秒）。
     *
     * 沉浸态是一组**必须同拍**的动画，不是一个独立动画：
     *
     * - `MainScreen` / `PlayerOverlayHost`：播放页覆盖层的淡入 / 淡出；
     * - `App`：窗口顶栏占位高度的涨落（背景因此铺到 / 退出窗口顶边）；
     * - `DesktopTitleBar`：标题栏除窗口钮外全部内容的淡出 / 淡入。
     *
     * 三处钉在同一个数上，读起来才是「一次交接」：顶栏让位的同时页面长出来。
     * ⚠️ 改这里之前先读上面三个调用点的注释。
     */
    const val PlayerExpandMs = 360

    /** Material 3 Emphasized Decelerate（适用于 400ms+ 宏观展开或小浮层弹出）。 */
    val EmphasizedDecelerateEasing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)

    /**
     * Material 3 Standard 缓动（0.2, 0.0, 0.0, 1.0）：
     * 适用于 200–260ms 级页面转场，起落均匀顺滑。
     */
    val StandardEasing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)

    /**
     * Material 3 Standard Decelerate 缓动（0.0, 0.0, 0.0, 1.0）：
     * 适用于入场淡入与桌面微幅上浮，起步即响应、收尾柔和。
     */
    val StandardDecelerateEasing = CubicBezierEasing(0.0f, 0.0f, 0.0f, 1.0f)

    /** 播放页共享元素（封面 / 标题 / 歌手 / 容器）的边界过渡，保持顺滑且不过度拖尾。 */
    @OptIn(ExperimentalSharedTransitionApi::class)
    val PlayerSharedBoundsTransform = BoundsTransform { _, _ ->
        spring(
            dampingRatio = 0.85f,
            stiffness = 480f,
            visibilityThreshold = Rect.VisibilityThreshold,
        )
    }

    /**
     * 单例 Expressive 动效方案：贴近标准 M3 Expressive 节拍（约 400/800/220 刚度），
     * 保持自然顺滑的轻弹性质感，同时避免低阻尼过度晃动。
     *
     * 单例本身保证跨重组引用稳定，不会触发 `animate*AsState` 误重启。
     */
    private val appMotionScheme: MotionScheme = object : MotionScheme {
        private val defaultSpatial = spring<Any>(dampingRatio = 0.8f, stiffness = 400f)
        private val fastSpatial = spring<Any>(dampingRatio = 0.72f, stiffness = 800f)
        private val slowSpatial = spring<Any>(dampingRatio = 0.82f, stiffness = 220f)
        private val defaultEffects = spring<Any>(dampingRatio = 1.0f, stiffness = 1400f)
        private val fastEffects = spring<Any>(dampingRatio = 1.0f, stiffness = 3200f)
        private val slowEffects = spring<Any>(dampingRatio = 1.0f, stiffness = 750f)

        @Suppress("UNCHECKED_CAST")
        override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = defaultSpatial as SpringSpec<T>

        @Suppress("UNCHECKED_CAST")
        override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = fastSpatial as SpringSpec<T>

        @Suppress("UNCHECKED_CAST")
        override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = slowSpatial as SpringSpec<T>

        @Suppress("UNCHECKED_CAST")
        override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = defaultEffects as SpringSpec<T>

        @Suppress("UNCHECKED_CAST")
        override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = fastEffects as SpringSpec<T>

        @Suppress("UNCHECKED_CAST")
        override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = slowEffects as SpringSpec<T>
    }

    /** 提供给 [CpTheme] 注入的稳定动效方案实例。 */
    fun motionScheme(): MotionScheme = appMotionScheme

    /** 常规位移：大多数位置 / 尺寸变化的默认值。 */
    @Composable
    @ReadOnlyComposable
    fun <T> spatial(): FiniteAnimationSpec<T> = MaterialTheme.motionScheme.defaultSpatialSpec()

    /** 快位移：图标、指示器等小控件的即时反馈。 */
    @Composable
    @ReadOnlyComposable
    fun <T> spatialFast(): FiniteAnimationSpec<T> = MaterialTheme.motionScheme.fastSpatialSpec()

    /** 慢位移：整页级转场、大面积元素。 */
    @Composable
    @ReadOnlyComposable
    fun <T> spatialSlow(): FiniteAnimationSpec<T> = MaterialTheme.motionScheme.slowSpatialSpec()

    /** 常规效果：颜色 / 透明度。**不带回弹**。 */
    @Composable
    @ReadOnlyComposable
    fun <T> effects(): FiniteAnimationSpec<T> = MaterialTheme.motionScheme.defaultEffectsSpec()

    /** 快效果：hover / press 之类的高频反馈。 */
    @Composable
    @ReadOnlyComposable
    fun <T> effectsFast(): FiniteAnimationSpec<T> = MaterialTheme.motionScheme.fastEffectsSpec()

    /** 慢效果：主题换色之类的大面积颜色过渡。 */
    @Composable
    @ReadOnlyComposable
    fun <T> effectsSlow(): FiniteAnimationSpec<T> = MaterialTheme.motionScheme.slowEffectsSpec()

    /**
     * 页面转场规格快照：一次取值，随处可用。
     *
     * 页面级 push/pop 转场刻意使用有界 [EmphasizedDecelerateEasing] 缓动而非无界低刚度弹簧：
     * Compose `IntOffset` 的 `VisibilityThreshold` 为 1px，在 1080p+ 屏幕上 25% 屏宽位移用
     * 软弹簧收尾长达 500–600ms，导致按钮返回比安卓预测性侧滑返回慢一倍以上。
     * 改用 Emphasized Decelerate 有界时长后，点击首帧即刻响应、约 210ms 干净落位且无尾帧滞留。
     */
    @Stable
    class Transitions internal constructor(
        private val pushEnterSlideSpec: FiniteAnimationSpec<IntOffset>,
        private val pushExitSlideSpec: FiniteAnimationSpec<IntOffset>,
        private val popEnterSlideSpec: FiniteAnimationSpec<IntOffset>,
        private val popExitSlideSpec: FiniteAnimationSpec<IntOffset>,
        private val pushEnterFadeSpec: FiniteAnimationSpec<Float>,
        private val popEnterFadeSpec: FiniteAnimationSpec<Float>,
        private val exitFadeSpec: FiniteAnimationSpec<Float>,
    ) {

        /**
         * 移动端页面路由转场（Parallax Depth Push / Pop）：
         *
         * - 进栈：新页从右侧 28% 处顺滑滑入并快速显影，旧页以 12% 视差向左退让并轻缩至 0.95x 沉入景深；
         * - 出栈：当前页在上层向右滑出轻缩消隐，下层目标页从 0.95x 景深与左侧视差自然浮回，
         *   与 Android 预测性侧滑返回保持一致的空间物理感。
         */
        fun mobilePage(isPop: Boolean): ContentTransform = if (isPop) {
            ((slideInHorizontally(popEnterSlideSpec) { -(it * 0.12f).roundToInt() } +
                scaleIn(tween(280, easing = StandardEasing), initialScale = 0.96f)) togetherWith
                (slideOutHorizontally(popExitSlideSpec) { (it * 0.30f).roundToInt() } +
                    scaleOut(tween(280, easing = StandardEasing), targetScale = 0.98f) +
                    fadeOut(exitFadeSpec)))
                .apply {
                    targetContentZIndex = -1f
                }
        } else {
            ((slideInHorizontally(pushEnterSlideSpec) { (it * 0.28f).roundToInt() }) togetherWith
                (slideOutHorizontally(pushExitSlideSpec) { -(it * 0.12f).roundToInt() } +
                    scaleOut(tween(280, easing = StandardEasing), targetScale = 0.96f) +
                    fadeOut(exitFadeSpec)))
                .apply {
                    targetContentZIndex = 1f
                }
        }

        /**
         * 桌面端页面钻入 / 返回转场（Fade Through + 方向微移）：
         *
         * 旧页在 110ms 内快速淡出并轻移，新页延迟 60ms 淡入并从方向微移 + 轻缩放顺滑落位：
         * 既保留退场过渡（避免 `ExitTransition.None` 在返回首帧重组时产生突兀闪跳），
         * 又通过错峰淡出/淡入杜绝两页透明文字叠加透底。
         */
        fun desktopRoute(isPop: Boolean): ContentTransform = if (isPop) {
            (fadeIn(tween(220, delayMillis = 60, easing = StandardDecelerateEasing)) +
                slideInHorizontally(tween(300, easing = StandardEasing)) {
                    -(it * 0.04f).roundToInt().coerceIn(24, 56)
                } +
                scaleIn(tween(300, easing = StandardEasing), initialScale = 0.98f)) togetherWith
                (fadeOut(tween(110, easing = FastOutLinearInEasing)) +
                    slideOutHorizontally(tween(140, easing = FastOutLinearInEasing)) {
                        (it * 0.03f).roundToInt().coerceIn(16, 40)
                    })
        } else {
            (fadeIn(tween(220, delayMillis = 60, easing = StandardDecelerateEasing)) +
                slideInHorizontally(tween(300, easing = StandardEasing)) {
                    (it * 0.04f).roundToInt().coerceIn(24, 56)
                } +
                scaleIn(tween(300, easing = StandardEasing), initialScale = 0.98f)) togetherWith
                (fadeOut(tween(110, easing = FastOutLinearInEasing)) +
                    slideOutHorizontally(tween(140, easing = FastOutLinearInEasing)) {
                        -(it * 0.02f).roundToInt().coerceIn(12, 28)
                    })
        }

        /**
         * 桌面端侧栏同级面板切换（Fade Through + 轻移）：
         *
         * 旧面板快速淡出，新面板错峰淡入轻移落位，杜绝叠加透底与生硬闪切。
         */
        fun desktopPane(toTabs: Boolean = false): ContentTransform {
            val offsetSign = if (toTabs) -1 else 1
            return (fadeIn(tween(220, delayMillis = 50, easing = StandardDecelerateEasing)) +
                slideInVertically(tween(280, easing = StandardEasing)) {
                    offsetSign * (it * 0.03f).roundToInt().coerceIn(16, 36)
                } +
                scaleIn(tween(280, easing = StandardEasing), initialScale = 0.985f)) togetherWith
                fadeOut(tween(110, easing = FastOutLinearInEasing))
        }

        /**
         * 桌面端歌单详情 / 每日推荐进入转场：
         * 旧页快速淡出不透底，新页错峰淡入配合轻缩放 + 方向微移与 CoverFlight 落位。
         */
        fun playlistEnter(): ContentTransform =
            (fadeIn(tween(220, delayMillis = 50, easing = StandardDecelerateEasing)) +
                slideInHorizontally(tween(300, easing = StandardEasing)) {
                    (it * 0.035f).roundToInt().coerceIn(20, 44)
                } +
                scaleIn(tween(300, easing = StandardEasing), initialScale = 0.975f)) togetherWith
                fadeOut(tween(110, easing = FastOutLinearInEasing))

        /**
         * M3 Shared Axis (X 轴横向位移) 页面切换转场动效（供局部步骤切换等场景复用）。
         *
         * @param isPop 是否为出栈 (Pop) 返回操作；false 为进栈 (Push) 前进操作
         */
        fun sharedAxisX(isPop: Boolean): ContentTransform = mobilePage(isPop = isPop)

        /**
         * M3 Shared Axis (Y 轴纵向位移) 页面切换转场动效。
         *
         * @param isPop 是否为出栈 (Pop) 返回操作；false 为进栈 (Push) 前进操作
         */
        fun sharedAxisY(isPop: Boolean): ContentTransform = if (isPop) {
            (slideInVertically(popEnterSlideSpec) { -(it * 0.12f).roundToInt() } +
                fadeIn(popEnterFadeSpec, initialAlpha = 0.78f)) togetherWith
                (slideOutVertically(popExitSlideSpec) { (it * 0.20f).roundToInt() } +
                    fadeOut(exitFadeSpec))
        } else {
            (slideInVertically(pushEnterSlideSpec) { (it * 0.20f).roundToInt() } +
                fadeIn(pushEnterFadeSpec)) togetherWith
                (slideOutVertically(pushExitSlideSpec) { -(it * 0.10f).roundToInt() } +
                    fadeOut(exitFadeSpec))
        }
    }
}

private val DefaultPageTransitions = CpMotion.Transitions(
    pushEnterSlideSpec = tween(durationMillis = 300, easing = CpMotion.StandardEasing),
    pushExitSlideSpec = tween(durationMillis = 280, easing = CpMotion.StandardEasing),
    popEnterSlideSpec = tween(durationMillis = 280, easing = CpMotion.StandardEasing),
    popExitSlideSpec = tween(durationMillis = 280, easing = CpMotion.StandardEasing),
    pushEnterFadeSpec = tween(durationMillis = 120, easing = LinearEasing),
    popEnterFadeSpec = tween(durationMillis = 120, easing = LinearEasing),
    exitFadeSpec = tween(durationMillis = 180, easing = FastOutLinearInEasing),
)

/**
 * 在组合期取一次转场规格，供**非组合**的 `transitionSpec` 使用。
 */
@Composable
fun rememberCpPageTransitions(): CpMotion.Transitions = remember { DefaultPageTransitions }
