package cp.player.app.ui.theme

import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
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
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.ui.Alignment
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
 * ⚠️ 这些 spec 由 `MaterialExpressiveTheme` 注入（见 [CpTheme]）。本应用使用
 * [CpMotion.motionScheme] 贴近官方 [MotionScheme.expressive] 的空间弹性节拍（带轻盈回弹），
 * 并在 effects 频道保持临界阻尼（绝不回弹），让交互起落既跟手又有 M3E 质感。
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
     * Material 3 Emphasized Accelerate（0.3, 0.0, 0.8, 0.15）。
     *
     * [Transitions.mobilePage] 退场侧用：出栈页前半程加速离场，与入场侧的减速落位成对
     * —— 这正是 PixelPlayerOSS `presentation/navigation/Transitions.kt` 的做法
     *（enter / popEnter 用 decelerate、exit / popExit 用 accelerate）。此前退场跟入场
     * 同曲线，观感上「去时不干脆」。
     */
    val EmphasizedAccelerateEasing = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)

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

    /**
     * 页面/内部切换时长档（毫秒）。同一拍的入/退子动画必须同拍起止：
     * slide 是最长子动画，fade/scale 短于它但同起点；退场 fade 与 slide 同拍（280），
     * 杜绝「fade 先消失、位移还在拖」的半透明空窗——那是掉帧观感主因。
     * 全部时长只写在这里，禁止调用点再裸写 tween(280)。
     */
    const val PageEnterMs = 400
    const val PagePopEnterMs = 360
    const val PageExitMs = 280
    const val DesktopEnterMs = 360
    const val DesktopExitMs = 180
    const val InternalSwitchMs = 300
    const val InternalBarMs = 260

    // 预构建 spec 单例：transitionSpec 会在动画期间被反复求值，
    // 在 lambda 内新建 tween 会持续分配并可能重启动画目标。只引用不新建。
    internal val pageEnterSlide = tween<IntOffset>(PageEnterMs, easing = EmphasizedDecelerateEasing)
    internal val pageEnterScale = tween<Float>(340, easing = EmphasizedDecelerateEasing)
    internal val pageEnterFade = tween<Float>(200, easing = StandardDecelerateEasing)
    internal val pagePopEnterSlide = tween<IntOffset>(PagePopEnterMs, easing = EmphasizedDecelerateEasing)
    internal val pagePopEnterScale = tween<Float>(300, easing = EmphasizedDecelerateEasing)
    internal val pageExitSlide = tween<IntOffset>(PageExitMs, easing = EmphasizedAccelerateEasing)
    internal val pageExitFade = tween<Float>(PageExitMs, easing = EmphasizedAccelerateEasing)
    internal val pageExitScale = tween<Float>(PageExitMs, easing = EmphasizedAccelerateEasing)
    internal val desktopEnterSlide = tween<IntOffset>(DesktopEnterMs, easing = EmphasizedDecelerateEasing)
    internal val desktopEnterScale = tween<Float>(320, easing = EmphasizedDecelerateEasing)
    internal val desktopEnterFade = tween<Float>(240, easing = StandardDecelerateEasing)
    internal val desktopExitSlide = tween<IntOffset>(DesktopExitMs, easing = EmphasizedAccelerateEasing)
    internal val desktopExitFade = tween<Float>(DesktopExitMs, easing = EmphasizedAccelerateEasing)
    internal val internalEnterSlide = tween<IntOffset>(InternalSwitchMs, easing = EmphasizedDecelerateEasing)
    internal val internalEnterScale = tween<Float>(InternalSwitchMs, easing = EmphasizedDecelerateEasing)
    internal val internalEnterFade = tween<Float>(200, easing = StandardDecelerateEasing)
    internal val internalExitSlide = tween<IntOffset>(260, easing = EmphasizedAccelerateEasing)
    internal val internalExitFade = tween<Float>(180, easing = EmphasizedAccelerateEasing)
    internal val internalExitScale = tween<Float>(260, easing = EmphasizedAccelerateEasing)
    internal val barEnterSpec = tween<IntOffset>(InternalBarMs, easing = EmphasizedDecelerateEasing)
    internal val barExitSpec = tween<IntOffset>(220, easing = EmphasizedAccelerateEasing)

    /** 播放页共享元素（封面 / 标题 / 歌手 / 容器）的边界过渡，保留 M3E 弹性空间感。 */
    @OptIn(ExperimentalSharedTransitionApi::class)
    val PlayerSharedBoundsTransform = BoundsTransform { _, _ ->
        spring(
            dampingRatio = 0.78f,
            stiffness = 420f,
            visibilityThreshold = Rect.VisibilityThreshold,
        )
    }

    /**
     * 播放器风格切换（Minimal ↔ Expressive）：Fade Through + 微缩放。
     *
     * 旧版式 180ms accelerate 淡出，新版式同拍淡入 + 300ms decelerate 微缩放落位；
     * 不再用 delay 错峰（错峰首帧空白 = 「卡一下」），封面/标题共享元素仍走
     * [PlayerSharedBoundsTransform]，不受这里影响。
     */
    private val playerStyleSwitchTransform: ContentTransform =
        (fadeIn(internalEnterFade) +
            scaleIn(internalEnterScale, initialScale = 0.985f)) togetherWith
            fadeOut(internalExitFade)

    fun playerStyleSwitch(): ContentTransform = playerStyleSwitchTransform

    /**
     * 沉浸栏收起/唤出：顶部栏向下滑出、底部栏向下滑出，带淡出。
     *
     * 此前顶/底栏用 `expandVertically/shrinkVertically` + 空间弹簧：弹簧对
     * `IntOffset`/高度的收尾在 1080p+ 屏幕上要 500–600ms，且回弹会让栏杆「晃一下」，
     * 跟歌词区涨高的速度对不上拍。这里统一用有界 tween：入场 decelerate（先快后缓落位）、
     * 退场 accelerate（干脆离场），入场 260ms / 退场 220ms，与歌词聚焦转场同拍。
     * Enter/ExitTransition 按 fromTop 分两路缓存，避免每次 AnimatedVisibility 求值新建。
     */
    private val immersiveBarEnterTop: EnterTransition =
        fadeIn(internalEnterFade) + slideInVertically(barEnterSpec) { -it }
    private val immersiveBarEnterBottom: EnterTransition =
        fadeIn(internalEnterFade) + slideInVertically(barEnterSpec) { it }
    private val immersiveBarExitTop: ExitTransition =
        fadeOut(internalExitFade) + slideOutVertically(barExitSpec) { -it }
    private val immersiveBarExitBottom: ExitTransition =
        fadeOut(internalExitFade) + slideOutVertically(barExitSpec) { it }

    fun immersiveBarEnter(fromTop: Boolean): EnterTransition =
        if (fromTop) immersiveBarEnterTop else immersiveBarEnterBottom

    fun immersiveBarExit(fromTop: Boolean): ExitTransition =
        if (fromTop) immersiveBarExitTop else immersiveBarExitBottom

    /**
     * 歌词聚焦（展开/收起）的内容转场：Shared Axis Y + 微缩放。
     *
     * 展开时歌词从下方 1/5 上浮落位（300ms），播放面向上 1/6 同拍退场轻放大；
     * 收起时反向。入退场同拍（300/260），不再让 fade(140) 跑在 slide(260) 前面。
     */
    fun lyricsFocus(expanding: Boolean): ContentTransform {
        val enter = fadeIn(internalEnterFade) +
            slideInVertically(internalEnterSlide) { height ->
                if (expanding) height / 5 else -height / 5
            } +
            scaleIn(
                internalEnterScale,
                initialScale = if (expanding) 0.97f else 0.985f,
            )
        val exit = fadeOut(pageExitFade) +
            slideOutVertically(internalExitSlide) { height ->
                if (expanding) -height / 6 else height / 6
            } +
            scaleOut(
                internalExitScale,
                targetScale = if (expanding) 1.015f else 0.97f,
            )
        return ContentTransform(
            targetContentEnter = enter,
            initialContentExit = exit,
            sizeTransform = SizeTransform(clip = false),
        ).apply {
            targetContentZIndex = if (expanding) 1f else -1f
        }
    }

    /**
     * 海报 ↔ 经典封面舞台切换：Fade Through + 轻缩放（无位移）。
     * 同拍 300/260，不再 delay 40ms 错峰；退场 fade 与 scale 同拍。
     */
    private val stageSwitchTransform: ContentTransform =
        (fadeIn(internalEnterFade) +
            scaleIn(internalEnterScale, initialScale = 0.96f)) togetherWith
            (fadeOut(internalExitFade) +
                scaleOut(internalExitScale, targetScale = 0.98f))

    fun stageSwitch(): ContentTransform = stageSwitchTransform

    /**
     * 底部播控切换（完整走带 ↔ 歌词极简条）：Fade Through + 纵向微移。
     *
     * 两条播控高度不同：新播控同拍淡入并纵向微移落位，高度被 SizeTransform
     * (clip=false) 平滑接住，不再 delay 50ms。两路各缓存一份避免反复分配。
     */
    fun transportSwitch(toLyrics: Boolean): ContentTransform {
        val enter = fadeIn(internalEnterFade) +
            slideInVertically(internalEnterSlide) { height ->
                if (toLyrics) height / 8 else -height / 8
            } +
            scaleIn(internalEnterScale, initialScale = 0.985f)
        val exit = fadeOut(internalExitFade)
        return ContentTransform(
            targetContentEnter = enter,
            initialContentExit = exit,
            sizeTransform = SizeTransform(clip = false),
        ).apply {
            targetContentZIndex = if (toLyrics) 1f else -1f
        }
    }

    /**
     * 单例 Expressive 动效方案：贴近官方 [MotionScheme.expressive] 的空间弹簧节拍，
     * 赋予位置 / 缩放 / 圆角变形自然的轻回弹，同时 effects 保持无回弹临界阻尼。
     *
     * 单例本身保证跨重组引用稳定，不会触发 `animate*AsState` 误重启。
     */
    private val appMotionScheme: MotionScheme = object : MotionScheme {
        private val defaultSpatial = spring<Any>(dampingRatio = 0.72f, stiffness = 380f)
        private val fastSpatial = spring<Any>(dampingRatio = 0.62f, stiffness = 800f)
        private val slowSpatial = spring<Any>(dampingRatio = 0.76f, stiffness = 200f)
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
    class Transitions internal constructor() {

        // 常用转场惰性缓存：transitionSpec 在动画期间会被反复求值，
        // 直接返回同一 ContentTransform 实例可避免反复分配与目标抖动。
        private var mobilePushCache: ContentTransform? = null
        private var mobilePopCache: ContentTransform? = null
        private var desktopPushCache: ContentTransform? = null
        private var desktopPopCache: ContentTransform? = null
        private var desktopPaneToTabsCache: ContentTransform? = null
        private var desktopPaneToContentCache: ContentTransform? = null
        private var playlistEnterCache: ContentTransform? = null
        private var sharedAxisXPushCache: ContentTransform? = null
        private var sharedAxisXPopCache: ContentTransform? = null
        private var sharedAxisYPushCache: ContentTransform? = null
        private var sharedAxisYPopCache: ContentTransform? = null

        /**
         * 移动端页面路由转场（Parallax Depth Push / Pop）：
         *
         * - 进栈：新页从右侧 28% 顺滑滑入（400ms decelerate，先快后缓、不抢跑），
         *   340ms 内轻缩放至 1.0 落位，200ms 淡入；旧页 12% 视差退让并轻缩沉入景深，
         *   fade/slide 同拍 280ms 一起走完，无半透明空窗；
         * - 出栈：当前页向右加速滑出（280ms 同拍淡出），下层从 0.95x 景深与左侧视差
         *   360ms 减速浮回，与 Android 预测性侧滑返回保持一致。
         *
         * 曲线分工（参考 PixelPlayerOSS `presentation/navigation/Transitions.kt`）：
         * 入场 emphasized decelerate、退场 emphasized accelerate。**禁止**再把 fade
         * 缩到半程时长——那是上一版「去时干脆但留空窗发飘」的原因。
         */
        fun mobilePage(isPop: Boolean): ContentTransform = if (isPop) {
            mobilePopCache ?: ((slideInHorizontally(pagePopEnterSlide) { -(it * 0.12f).roundToInt() } +
                scaleIn(pagePopEnterScale, initialScale = 0.95f) +
                fadeIn(pageEnterFade)) togetherWith
                (slideOutHorizontally(pageExitSlide) { (it * 0.30f).roundToInt() } +
                    scaleOut(pageExitScale, targetScale = 0.98f) +
                    fadeOut(pageExitFade)))
                .also { mobilePopCache = it.apply { targetContentZIndex = -1f } }
        } else {
            mobilePushCache ?: ((slideInHorizontally(pageEnterSlide) { (it * 0.28f).roundToInt() } +
                scaleIn(pageEnterScale, initialScale = 0.94f) +
                fadeIn(pageEnterFade)) togetherWith
                (slideOutHorizontally(pageExitSlide) { -(it * 0.12f).roundToInt() } +
                    scaleOut(pageExitScale, targetScale = 0.96f) +
                    fadeOut(pageExitFade)))
                .also { mobilePushCache = it.apply { targetContentZIndex = 1f } }
        }

        /**
         * 桌面端页面钻入 / 返回转场（Fade Through + 方向微移）：
         *
         * 新页 360ms 同拍淡入+微移+轻缩放落位（**取消 60ms delay** —— delay 首帧
         * 空白正是「进入太急/卡一下」的来源）；旧页 180ms 同拍淡出轻移，
         * 与新页前半程重叠即可，仍保留退场过渡避免闪跳，且两页同拍淡入淡出
         * 不会叠加透底（同拍≠同透明度峰值，accelerate/decelerate 错开峰值）。
         */
        fun desktopRoute(isPop: Boolean): ContentTransform = if (isPop) {
            desktopPopCache ?: ((fadeIn(desktopEnterFade) +
                slideInHorizontally(desktopEnterSlide) {
                    -(it * 0.04f).roundToInt().coerceIn(24, 56)
                } +
                scaleIn(desktopEnterScale, initialScale = 0.975f)) togetherWith
                (fadeOut(desktopExitFade) +
                    slideOutHorizontally(desktopExitSlide) {
                        (it * 0.03f).roundToInt().coerceIn(16, 40)
                    })).also { desktopPopCache = it }
        } else {
            desktopPushCache ?: ((fadeIn(desktopEnterFade) +
                slideInHorizontally(desktopEnterSlide) {
                    (it * 0.04f).roundToInt().coerceIn(24, 56)
                } +
                scaleIn(desktopEnterScale, initialScale = 0.975f)) togetherWith
                (fadeOut(desktopExitFade) +
                    slideOutHorizontally(desktopExitSlide) {
                        -(it * 0.02f).roundToInt().coerceIn(12, 28)
                    })).also { desktopPushCache = it }
        }

        /**
         * 桌面端侧栏同级面板切换（Fade Through + 轻移）：
         *
         * 新面板 360ms 同拍淡入轻移落位（取消 50ms delay），旧面板 180ms 淡出。
         * 曲线与 [desktopRoute] 一致，不再单独用 Standard/FastOutLinearIn。
         */
        fun desktopPane(toTabs: Boolean = false): ContentTransform {
            if (toTabs) {
                desktopPaneToTabsCache?.let { return it }
            } else {
                desktopPaneToContentCache?.let { return it }
            }
            val offsetSign = if (toTabs) -1 else 1
            val result = (fadeIn(desktopEnterFade) +
                slideInVertically(desktopEnterSlide) {
                    offsetSign * (it * 0.03f).roundToInt().coerceIn(16, 36)
                } +
                scaleIn(desktopEnterScale, initialScale = 0.985f)) togetherWith
                fadeOut(desktopExitFade)
            if (toTabs) desktopPaneToTabsCache = result else desktopPaneToContentCache = result
            return result
        }

        /**
         * 桌面端歌单详情 / 每日推荐进入转场：
         * 旧页 180ms 淡出，新页 360ms 同拍淡入配合轻缩放 + 方向微移与 CoverFlight 落位。
         * 曲线与 [desktopRoute] 一致（此前一直是旧 Standard/FastOutLinearIn）。
         */
        fun playlistEnter(): ContentTransform =
            playlistEnterCache ?: ((fadeIn(desktopEnterFade) +
                slideInHorizontally(desktopEnterSlide) {
                    (it * 0.035f).roundToInt().coerceIn(20, 44)
                } +
                scaleIn(desktopEnterScale, initialScale = 0.975f)) togetherWith
                fadeOut(desktopExitFade)).also { playlistEnterCache = it }

        /**
         * M3 Shared Axis (X 轴横向位移) 页面切换转场动效（供局部步骤切换等场景复用）。
         *
         * @param isPop 是否为出栈 (Pop) 返回操作；false 为进栈 (Push) 前进操作
         */
        fun sharedAxisX(isPop: Boolean): ContentTransform =
            if (isPop) sharedAxisXPopCache ?: mobilePage(isPop = true).also { sharedAxisXPopCache = it }
            else sharedAxisXPushCache ?: mobilePage(isPop = false).also { sharedAxisXPushCache = it }

        /**
         * M3 Shared Axis (Y 轴纵向位移) 页面切换转场动效。
         *
         * @param isPop 是否为出栈 (Pop) 返回操作；false 为进栈 (Push) 前进操作
         */
        fun sharedAxisY(isPop: Boolean): ContentTransform = if (isPop) {
            sharedAxisYPopCache ?: ((slideInVertically(pagePopEnterSlide) { -(it * 0.12f).roundToInt() } +
                fadeIn(pageEnterFade, initialAlpha = 0.78f)) togetherWith
                (slideOutVertically(pageExitSlide) { (it * 0.20f).roundToInt() } +
                    fadeOut(pageExitFade))).also { sharedAxisYPopCache = it }
        } else {
            sharedAxisYPushCache ?: ((slideInVertically(pageEnterSlide) { (it * 0.20f).roundToInt() } +
                fadeIn(pageEnterFade)) togetherWith
                (slideOutVertically(pageExitSlide) { -(it * 0.10f).roundToInt() } +
                    fadeOut(pageExitFade))).also { sharedAxisYPushCache = it }
        }
    }
}

/**
 * 页面转场单例。规格内嵌为 [CpMotion] 预构建 tween（见其时长档注释），
 * 这里只保留壳身份稳定；常用 ContentTransform 在 Transitions 内惰性缓存。
 */
private val DefaultPageTransitions = CpMotion.Transitions()

/**
 * 在组合期取一次转场规格，供**非组合**的 `transitionSpec` 使用。
 */
@Composable
fun rememberCpPageTransitions(): CpMotion.Transitions = remember { DefaultPageTransitions }
