package cp.player.app.ui.component

import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpChromeSurface
import cp.player.app.ui.theme.cpElevatedSurface
import cp.player.app.ui.theme.cpSheetSurface
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.LocalPureBlack

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.ui.anim.CoverFlight
import cp.player.app.ui.anim.coverFlightTarget
import cp.player.app.ui.feedback.CpHaptic
import cp.player.app.ui.feedback.LocalCpHaptics
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.DesktopShell
import cp.player.app.ui.util.LocalKeyboardSurfaceActive
import cp.player.app.ui.util.LyricOffsetManager
import cp.player.app.ui.util.QueueToggleRegistry
import cp.player.app.ui.util.SeekAvailability
import cp.player.app.ui.util.next
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.TrackSummary
import cp.player.core.playback.LyricsState
import cp.player.core.playback.PlaybackUiState
import cp.player.core.playback.RepeatMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 底部 MiniBar。
 *
 * 视觉：顶圆角 28dp + 底圆角 16dp 的 Card，surfaceContainerHigh 色，2dp 抬升阴影；
 * 内含 48dp 封面 / 标题 / 歌手 / 上一首 + 播放暂停 + 下一首；下方贴底一条**直线**进度条。
 *
 * Expressive 化的两处：
 * - 进度条用 [CpLinearProgress]（M3 Expressive 的非波形形态：圆头 + 末端 stop indicator）。
 *   ⚠️ **这里刻意不用 [CpWavyProgress]**：波形要靠"高度"才能看出起伏，压到 4dp 的窄条上
 *   只剩一团抖动的色块，而迷你播放器是**余光扫一眼**的地方 —— 直线更易读也更安静。
 *   波形留给桌面播放页那条大尺度、可拖动的 [CpSeekBar]
 *   （移动端播放页已改用旧版同款直线进度条 [CpPlainSeekBar]）。
 * - 播放/暂停换成 [CpPlayPauseButton]，按下时圆角收缩 + 图标回弹。
 *
 * ## 两套排布：手机三按钮 / 桌面三区
 *
 * 判据是 [LocalWindowChromeActive]（**窗口 chrome 是否接管**）而不是平台 ——
 * 与 `AppScaffold` / `MainScreen` 的顶栏判据同源：宽屏平板走的是同一套桌面外壳。
 *
 * - 手机（默认）：封面 + 两行文字 + 上一首/播放/下一首。底栏在手机上只有 ~360dp 宽，
 *   再塞随机 / 循环 / 队列只会把歌名挤成两个字。
 * - 桌面（[MiniPlayerDesktopBar]）：左 = 封面 + 曲目（溢出走 [CpText] 跑马灯）+ 喜欢；
 *   中 = 随机 / 上一首 / 播放 / 下一首 / 循环；右 = 队列 / 音量 / 音质 / 更多。
 *   桌面窗口最窄也有 900dp，横向空间足够 —— 这些控件在桌面播放页里本来就有，
 *   底栏没有的话，想切循环 / 调音量就必须先进播放页。
 *
 * 小按钮一律**不带常驻底色**（M3 Expressive 的次级动作语汇）：只有悬停 / 激活时才浮出
 * 一层淡底或主色，静止时与底栏融为一体。唯一有实底的是播放键 —— 它是这一屏的主动作。
 *
 * 点击主体区域 → [onClick]（展开全屏播放页）。
 * 仅当 [PlaybackUiState.currentTrack] 非空时渲染。
 */
internal enum class MiniPlayerPresentation {
    TabletFloating,
    DesktopFloating,
    DesktopDocked,

    /**
     * 手机悬浮态：底栏还在 / 底栏已收尽。
     *
     * ⚠️ 这两个值**刻意渲染成同一套版式**：形态差异（外边距、圆角、内边距、主按钮尺寸）
     * 全部由 `bottomBarCollapse` 连续插值，而不是靠枚举切换两套常量。留着两个值只是为了
     * 让「当前停靠在底栏上还是已经贴到屏幕底边」这件事在调用侧可读。
     */
    MobileFloatingAboveNav,
    MobileFloatingCapsule,
    MobileDocked,
}

internal fun resolveMiniPlayerPresentation(
    isDesktopChrome: Boolean,
    isTablet: Boolean,
    isFloatingPreference: Boolean,
    isDockedToBottomBar: Boolean,
    /**
     * 手机底栏样式：只有全宽贴边底栏才允许走 [MiniPlayerPresentation.MobileDocked] 的
     * 无缝贴边形态。悬浮胶囊底栏（左右留白、四角圆角、底部悬空）下，即使迷你播放器
     * 偏好为贴边，也降级为悬浮在底栏上方的卡片 —— 全宽方形卡片压在圆角胶囊顶上
     * 两侧会悬空、与本体底色也融不到一起。默认 `DEFAULT` 保证既有调用 / 测试不变。
     */
    bottomBarStyle: cp.player.app.ui.theme.BottomBarStyle = cp.player.app.ui.theme.BottomBarStyle.DEFAULT,
): MiniPlayerPresentation = when {
    isTablet && !isDesktopChrome -> MiniPlayerPresentation.TabletFloating
    isDesktopChrome && isFloatingPreference -> MiniPlayerPresentation.DesktopFloating
    isDesktopChrome -> MiniPlayerPresentation.DesktopDocked
    !isFloatingPreference && bottomBarStyle == cp.player.app.ui.theme.BottomBarStyle.FULL_WIDTH ->
        MiniPlayerPresentation.MobileDocked
    isDockedToBottomBar -> MiniPlayerPresentation.MobileFloatingAboveNav
    else -> MiniPlayerPresentation.MobileFloatingCapsule
}

internal fun computeMobileDockedBottomGeometry(
    barVisibleDp: Dp,
    navBarPresence: Float,
    navigationBarInset: Dp,
): Pair<Dp, Dp> {
    val effectiveNavBar = (barVisibleDp * navBarPresence.coerceIn(0f, 1f)).coerceAtLeast(0.dp)
    val innerBottomInset = (navigationBarInset - effectiveNavBar).coerceAtLeast(0.dp)
    return effectiveNavBar to innerBottomInset
}

/**
 * 手机端贴边融合底栏（[MiniPlayerPresentation.MobileDocked]）的安全区与边距度量。
 */
internal data class MobileDockedLayoutMetrics(
    val effectiveBottomInset: Dp,
    val rowHorizontalPadding: Dp,
    val progressHorizontalPadding: Dp,
    val progressBottomPadding: Dp,
)

/**
 * 计算屏幕物理圆角在距底边 [distanceFromBottom] 高度处向内收进的水平距离。
 *
 * 按圆弧几何 `R - sqrt(R² - (R - y)²)` 求解；超出圆角高度或半径非正时返回 `0.dp`。
 */
internal fun computeScreenCornerHorizontalInward(
    distanceFromBottom: Dp,
    cornerRadius: Dp,
): Dp {
    if (cornerRadius <= 0.dp || distanceFromBottom >= cornerRadius) return 0.dp
    val y = distanceFromBottom.coerceAtLeast(0.dp).value
    val r = cornerRadius.value
    val dy = r - y
    val dx = (r - sqrt((r * r - dy * dy).coerceAtLeast(0f))).coerceAtLeast(0f)
    return dx.dp
}

/**
 * 根据底部导航栏可见高度、物理屏幕圆角与系统手势栏高度，计算手机贴边迷你控制栏的安全留白。
 *
 * 贴边形态本身保持直角，和全宽导航栏拼成同色底座；物理屏幕圆角只用于外推进度条与控制区，
 * 避免内容被屏幕圆角裁切。[collapse] 把底栏下沉过程连成一段：底栏沉多少（0 → 1），
 * 内底垫与进度留白就补多少，避免在底栏消失的一帧整块跳变。
 */
internal fun computeMobileDockedLayoutMetrics(
    hasBottomNavBarBelow: Boolean,
    bottomEdgeGap: Dp,
    dockedBottomInset: Dp,
    screenCorner: Dp,
    physicalBottomCorner: Dp,
    hasPhysicalScreenCorners: Boolean,
    /** 底栏收起进度：0 = 底栏全显，1 = 底栏收尽 / 本页没有底栏。 */
    collapse: Float = if (hasBottomNavBarBelow) 0f else 1f,
    minBottomFloor: Dp = if (hasPhysicalScreenCorners) 10.dp * collapse.coerceIn(0f, 1f) else 0.dp,
): MobileDockedLayoutMetrics {
    val t = collapse.coerceIn(0f, 1f)
    val safeGap = bottomEdgeGap.coerceAtLeast(0.dp)
    val safeInset = dockedBottomInset.coerceAtLeast(0.dp)
    val effectiveBottomInset = maxOf(safeInset, minBottomFloor.coerceAtLeast(0.dp))
    val progressBottomPadding = lerp(6.dp, 8.dp, t)
    val effectiveCorner = if (hasPhysicalScreenCorners) {
        maxOf(screenCorner, physicalBottomCorner).coerceAtLeast(0.dp)
    } else {
        0.dp
    }

    val progressDistanceFromBottom = safeGap + effectiveBottomInset + progressBottomPadding + 2.dp
    val progressInward = computeScreenCornerHorizontalInward(progressDistanceFromBottom, effectiveCorner)
    val progressHorizontalPadding = maxOf(16.dp, progressInward + 16.dp)

    val rowDistanceFromBottom = safeGap + effectiveBottomInset + progressBottomPadding + 4.dp + 6.dp
    val rowInward = computeScreenCornerHorizontalInward(rowDistanceFromBottom, effectiveCorner)
    val rowHorizontalPadding = maxOf(16.dp, rowInward + 12.dp)

    return MobileDockedLayoutMetrics(
        effectiveBottomInset = effectiveBottomInset,
        rowHorizontalPadding = rowHorizontalPadding,
        progressHorizontalPadding = progressHorizontalPadding,
        progressBottomPadding = progressBottomPadding,
    )
}

internal fun computeDesktopDockedRuleStartInset(
    sidebarInset: Dp,
    cornerRadius: Dp = CpShellCornerRadius,
): Dp = if (sidebarInset > 0.dp) sidebarInset + cornerRadius else 0.dp

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun SharedTransitionScope.MiniPlayer(
    state: PlaybackUiState,
    animatedVisibilityScope: androidx.compose.animation.AnimatedVisibilityScope,
    onClick: () -> Unit,
    onTogglePlay: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrev: () -> Unit = {},
    isDockedToBottomBar: Boolean = true,
    isFloating: Boolean = true,
    dockedBottomInset: Dp = 0.dp,
    dockedBottomGap: Dp = 0.dp,
    hasBottomNavBarBelow: Boolean = isDockedToBottomBar,
    /**
     * 底部导航栏的**收起进度**：`0` = 底栏全显，`1` = 底栏已收尽 / 本页根本没有底栏。
     *
     * 由宿主一路传下来（`MainScreen` 发布 `DesktopShell.miniPlayerBottomBarCollapseFraction`
     * → `App` 的 `GlobalMiniPlayerBarOverlay` → 这里），与底栏自身的下沉量**是同一个数**。
     * 小播放器的圆角、外边距、内容让位因此全部由它连续驱动：底栏一边沉、卡片一边收，
     * 而不是各自在阈值处硬切（旧实现按 `底栏可见高度 > 36dp` / `> 2dp` 两个阈值整块跳变，
     * 端上表现为「滑到一半卡片突然变矮一截」）。
     *
     * 负值表示调用方没接这条线：此时退化为按 [hasBottomNavBarBelow] 取 `0` / `1`。
     */
    bottomBarCollapse: Float = -1f,
    /**
     * 手机底栏样式（贯穿形态决策）：见 [resolveMiniPlayerPresentation]。
     * 宿主按设置流喂入；合成根默认 `DEFAULT` 兜底，与真实偏好不一致时最多只是
     * 形态晚一帧跟上，不会错位计算落点（落点全在宿主算）。
     */
    bottomBarStyle: cp.player.app.ui.theme.BottomBarStyle = cp.player.app.ui.theme.BottomBarStyle.DEFAULT,
    shellChromeColor: Color = cpChromeSurface(),
    mobileDockedSurfaceColor: Color = if (LocalIsDarkTheme.current) {
        MaterialTheme.colorScheme.surfaceContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    },
    shellOutlineVariant: Color = MaterialTheme.colorScheme.outlineVariant,
    modifier: Modifier = Modifier,
) {
    val track = state.currentTrack ?: return
    // 封面飞行落点：飞行未落位时把自己的封面藏起来，由飞行器顶替显示。
    val hideCover = CoverFlight.isFlyingTo(CoverFlight.TARGET_MINI)
    val progress = if (state.durationMs > 0) {
        (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f)
    } else 0f
    val desktop = LocalWindowChromeActive.current
    val isTablet = isTabletLayout()
    val presentation = resolveMiniPlayerPresentation(
        isDesktopChrome = desktop,
        isTablet = isTablet,
        isFloatingPreference = isFloating,
        isDockedToBottomBar = isDockedToBottomBar,
        bottomBarStyle = bottomBarStyle,
    )
    val isTabletFloating = presentation == MiniPlayerPresentation.TabletFloating
    val isDesktopDocked = presentation == MiniPlayerPresentation.DesktopDocked
    val isMobileDocked = presentation == MiniPlayerPresentation.MobileDocked
    val isEdgeDocked = isDesktopDocked || isMobileDocked
    val isMobileFloating = presentation == MiniPlayerPresentation.MobileFloatingCapsule ||
        presentation == MiniPlayerPresentation.MobileFloatingAboveNav
    // 底栏收起进度：0 = 贴在底栏上，1 = 底栏收尽（贴着屏幕底边）。手机端**所有**形态参数
    // 都由这一个连续量插值出来 —— 这是「跟着底栏一起变」而不是「到阈值才变」的关键。
    val collapse = when {
        bottomBarCollapse >= 0f -> bottomBarCollapse.coerceIn(0f, 1f)
        hasBottomNavBarBelow -> 0f
        else -> 1f
    }
    // 手机悬浮态的收敛量：8dp 边距 / 28+20dp 圆角 / 12dp 内边距 → 12dp / 32+32dp / 16dp。
    val floatingMorph = if (isMobileFloating) collapse else 0f
    val coverCorner by animateDpAsState(
        targetValue = when {
            state.isPlaying -> 24.dp
            isMobileFloating -> lerp(12.dp, 18.dp, floatingMorph)
            isTabletFloating -> 11.dp
            else -> 12.dp
        },
        animationSpec = CpMotion.spatial(),
        label = "miniCoverCornerMorph",
    )
    val coverShape = remember(coverCorner) { RoundedCornerShape(coverCorner.coerceAtLeast(0.dp)) }
    val press = rememberPressedScale()
    val s = cpStrings()
    val showLyrics by AppModel.showMiniPlayerLyricsFlow.collectAsState()
    val secondLineText = if (showLyrics) currentLyricLine(state) else ""
    var wheelSeekTarget by remember(track.id) { mutableStateOf<Long?>(null) }
    var wheelSeekJob by remember { mutableStateOf<Job?>(null) }
    val wheelSeekScope = rememberCoroutineScope()
    LaunchedEffect(track.id) {
        wheelSeekJob?.cancel()
        wheelSeekTarget = null
    }

    // 外边距：贴边模式（桌面融合 / 手机贴边底片）为 0dp；手机悬浮态 8dp → 底栏收尽后 12dp；
    // 平板右下角悬浮小窗态 16dp。
    val targetHorizontalMargin = when (presentation) {
        MiniPlayerPresentation.DesktopDocked,
        MiniPlayerPresentation.MobileDocked -> 0.dp
        MiniPlayerPresentation.TabletFloating -> 16.dp
        MiniPlayerPresentation.DesktopFloating -> 20.dp
        MiniPlayerPresentation.MobileFloatingAboveNav,
        MiniPlayerPresentation.MobileFloatingCapsule -> lerp(8.dp, 12.dp, floatingMorph)
    }
    val targetVerticalMargin = when (presentation) {
        MiniPlayerPresentation.DesktopDocked,
        MiniPlayerPresentation.MobileDocked -> 0.dp
        MiniPlayerPresentation.DesktopFloating -> 8.dp
        else -> 4.dp
    }
    val animatedStartMargin by animateDpAsState(
        targetValue = targetHorizontalMargin,
        animationSpec = CpMotion.spatial(),
        label = "miniPlayerStartMargin",
    )
    val animatedEndMargin by animateDpAsState(
        targetValue = targetHorizontalMargin,
        animationSpec = CpMotion.spatial(),
        label = "miniPlayerEndMargin",
    )
    val animatedVerticalMargin by animateDpAsState(
        targetValue = targetVerticalMargin,
        animationSpec = CpMotion.spatial(),
        label = "miniPlayerVerticalMargin",
    )

    val screenCorner = rememberScreenCornerRadius()
    val physicalBottomCorner = rememberPhysicalBottomScreenCornerRadius()
    val hasPhysicalScreenCorners = isAndroidPlatform() || physicalBottomCorner > 0.dp
    val mobileDockedMetrics = computeMobileDockedLayoutMetrics(
        hasBottomNavBarBelow = hasBottomNavBarBelow,
        bottomEdgeGap = dockedBottomGap,
        dockedBottomInset = dockedBottomInset,
        screenCorner = screenCorner,
        physicalBottomCorner = physicalBottomCorner,
        hasPhysicalScreenCorners = hasPhysicalScreenCorners,
        // 底栏沉多少，内底垫与进度留白就跟多少；贴边卡片本身保持直角。
        collapse = collapse,
    )

    // 内边距：贴边与悬浮态取 16dp 宽裕键线（贴屏幕底边时随物理圆角外推）；
    // 手机悬浮态随底栏收起从 12dp 长到 16dp；平板小窗 14dp
    val targetInnerHorizontalPadding = when (presentation) {
        MiniPlayerPresentation.TabletFloating -> 14.dp
        MiniPlayerPresentation.DesktopDocked -> 16.dp
        MiniPlayerPresentation.MobileDocked -> mobileDockedMetrics.rowHorizontalPadding
        MiniPlayerPresentation.DesktopFloating -> 16.dp
        MiniPlayerPresentation.MobileFloatingAboveNav,
        MiniPlayerPresentation.MobileFloatingCapsule -> lerp(12.dp, 16.dp, floatingMorph)
    }
    val animatedInnerHorizontalPadding by animateDpAsState(
        targetValue = targetInnerHorizontalPadding,
        animationSpec = CpMotion.spatial(),
        label = "miniPlayerInnerHorizontalPadding",
    )

    // 底部进度条水平留白：贴边模式随屏幕圆角避让（至少 16dp）；平板 16dp；
    // 手机悬浮态随底栏收起从 12dp 外推到 20dp（贴底后要让开大圆角）
    val targetProgressHorizontalPadding = when (presentation) {
        MiniPlayerPresentation.TabletFloating,
        MiniPlayerPresentation.DesktopDocked -> 16.dp
        MiniPlayerPresentation.MobileDocked -> mobileDockedMetrics.progressHorizontalPadding
        MiniPlayerPresentation.DesktopFloating -> 20.dp
        MiniPlayerPresentation.MobileFloatingAboveNav,
        MiniPlayerPresentation.MobileFloatingCapsule -> lerp(12.dp, 20.dp, floatingMorph)
    }
    val animatedProgressHorizontalPadding by animateDpAsState(
        targetValue = targetProgressHorizontalPadding,
        animationSpec = CpMotion.spatial(),
        label = "miniPlayerProgressHorizontalPadding",
    )
    val animatedDockedProgressBottomPadding by animateDpAsState(
        targetValue = if (isMobileDocked) mobileDockedMetrics.progressBottomPadding else 8.dp,
        animationSpec = CpMotion.spatial(),
        label = "miniPlayerProgressBottomPadding",
    )

    // 手机悬浮态：底栏还在时是 28/20dp 的「贴在导航栏上方的卡片」，底栏收尽后一路长到
    // 32/32dp —— 与屏幕同心，边框与屏幕边框处处等距。中间过程由 [floatingMorph] 连续插值，
    // 所以「底栏沉下去」与「卡片变圆、让开屏幕圆角」是同一次运动。
    // 贴边融合态下桌面端保持直角；手机端底部与全宽导航栏直角拼接，
    // 顶部保留 sheet 圆角并配合内边距，让迷你条从导航底座上抬起来。
    val floatingCorner = remember(screenCorner, targetHorizontalMargin) {
        (screenCorner - targetHorizontalMargin).coerceAtLeast(0.dp)
    }
    val targetTopCorner = when (presentation) {
        MiniPlayerPresentation.DesktopDocked -> 0.dp
        MiniPlayerPresentation.MobileDocked -> 28.dp
        MiniPlayerPresentation.DesktopFloating -> 32.dp
        MiniPlayerPresentation.TabletFloating -> 22.dp
        MiniPlayerPresentation.MobileFloatingAboveNav,
        MiniPlayerPresentation.MobileFloatingCapsule -> lerp(28.dp, 32.dp, floatingMorph)
    }
    val targetBottomCorner = when (presentation) {
        MiniPlayerPresentation.DesktopDocked,
        MiniPlayerPresentation.MobileDocked -> 0.dp
        MiniPlayerPresentation.DesktopFloating -> 32.dp
        MiniPlayerPresentation.TabletFloating -> 22.dp
        MiniPlayerPresentation.MobileFloatingAboveNav,
        MiniPlayerPresentation.MobileFloatingCapsule -> lerp(20.dp, 32.dp, floatingMorph)
    }
    val animatedBottomCorner by animateDpAsState(
        targetValue = targetBottomCorner,
        animationSpec = CpMotion.spatial(),
        label = "miniPlayerBottomCorner",
    )
    val animatedTopCorner by animateDpAsState(
        targetValue = targetTopCorner,
        animationSpec = CpMotion.spatial(),
        label = "miniPlayerTopCorner",
    )
    val currentShape = remember(animatedTopCorner, animatedBottomCorner) {
        RoundedCornerShape(
            topStart = animatedTopCorner.coerceAtLeast(0.dp),
            topEnd = animatedTopCorner.coerceAtLeast(0.dp),
            bottomStart = animatedBottomCorner.coerceAtLeast(0.dp),
            bottomEnd = animatedBottomCorner.coerceAtLeast(0.dp),
        )
    }

    // 队列弹层 / 「更多」弹层的开关。
    var showQueueSheet by remember { mutableStateOf(false) }
    val keyboardSurfaceActive = LocalKeyboardSurfaceActive.current
    val queueEntry = remember {
        QueueToggleRegistry.Entry(
            surfaceActive = keyboardSurfaceActive,
            priority = 1,
            onToggle = { showQueueSheet = !showQueueSheet },
        )
    }
    SideEffect { queueEntry.surfaceActive = keyboardSurfaceActive }
    DisposableEffect(queueEntry) {
        QueueToggleRegistry.register(queueEntry)
        onDispose { QueueToggleRegistry.unregister(queueEntry) }
    }
    val moreSheets = rememberPlayerMoreSheetState()
    val isDark = LocalIsDarkTheme.current
    val pureBlack = LocalPureBlack.current
    val isDesktopFloating = presentation == MiniPlayerPresentation.DesktopFloating
    val surfaceWidthModifier = when {
        isTabletFloating -> Modifier.widthIn(min = 280.dp, max = 368.dp).fillMaxWidth()
        isDesktopFloating -> Modifier.widthIn(max = 980.dp).fillMaxWidth()
        else -> Modifier.fillMaxWidth()
    }

    val outlineColor = MaterialTheme.colorScheme.outlineVariant
    val glassBorderBrush = remember(isDark, isTabletFloating, outlineColor) {
        val bottomAlpha = when {
            isTabletFloating -> if (isDark) 0.14f else 0.22f
            isDark -> 0.10f
            else -> 0.18f
        }
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (isDark) 0.16f else 0.55f),
                outlineColor.copy(alpha = bottomAlpha),
            ),
        )
    }
    val mobileBottomSeamColor = shellOutlineVariant.copy(
        alpha = when {
            pureBlack -> 0.22f
            isDark -> 0.16f
            else -> 0.18f
        },
    )
    val density = LocalDensity.current
    val haptics = LocalCpHaptics.current
    val swipeThresholdPx = with(density) { 32.dp.toPx() }
    val horizontalSwipeThresholdPx = with(density) { 52.dp.toPx() }
    val horizontalSwipeMaxDragPx = with(density) { 72.dp.toPx() }
    val mobileSwipeOffsetX = remember { Animatable(0f) }
    val mobileSwipeScope = rememberCoroutineScope()
    val mobileSwipeResetSpec = CpMotion.spatial<Float>()
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnSkipNext by rememberUpdatedState(onSkipNext)
    val currentOnSkipPrev by rememberUpdatedState(onSkipPrev)
    val safeVerticalMargin = animatedVerticalMargin.coerceAtLeast(0.dp)
    val safeDockedBottomInset = dockedBottomInset.coerceAtLeast(0.dp)
    val isMobilePhoneBar = !desktop && !isTabletFloating

    val useTonalFloatingPill = isMobileFloating && !pureBlack && !LocalLiquidGlassEnabled.current
    val tonalPillContainer = androidx.compose.ui.graphics.lerp(
        MaterialTheme.colorScheme.primaryContainer,
        MaterialTheme.colorScheme.surfaceContainerHigh,
        if (isDark) 0.26f else 0.14f,
    )
    val tonalPillInk = MaterialTheme.colorScheme.onPrimaryContainer
    val tonalPillSubInk = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
    val miniBarSurfaceColor = if (LocalLiquidGlassEnabled.current) {
        Color.Transparent
    } else {
        when {
            presentation == MiniPlayerPresentation.DesktopDocked -> shellChromeColor
            presentation == MiniPlayerPresentation.MobileDocked -> mobileDockedSurfaceColor
            presentation == MiniPlayerPresentation.TabletFloating -> cpElevatedSurface()
            useTonalFloatingPill -> tonalPillContainer
            else -> cpCardSurface()
        }
    }

    Surface(
        onClick = onClick,
        interactionSource = press.first,
        shape = currentShape,
        modifier = modifier
            .then(surfaceWidthModifier)
            .padding(
                start = animatedStartMargin.coerceAtLeast(0.dp),
                end = animatedEndMargin.coerceAtLeast(0.dp),
                top = safeVerticalMargin,
                bottom = safeVerticalMargin,
            )
            .then(if (isEdgeDocked) Modifier else press.second)
            .then(
                if (isMobileDocked) {
                    Modifier.drawWithContent {
                        drawContent()
                        val strokePx = 0.75.dp.toPx()
                        val half = strokePx / 2f
                        // 头顶 arch 高光已删：它与玻璃 sheen 叠在同一条顶边上，
                        // 在新底栏下表现为卡片上方一层偏白过渡（用户截图反馈）。
                        // 贴边底座不再画底部接缝/阴影线（用户反馈多余）；保留 drawContent，
                        // 但把透明度固定为 0，避免底栏与迷你条之间出现额外描边。
                        val seamAlpha = 0f
                        if (seamAlpha > 0.01f && size.height > strokePx && size.width > 0f) {
                            val seamColor = mobileBottomSeamColor.copy(
                                alpha = mobileBottomSeamColor.alpha * seamAlpha,
                            )
                            val seamRadiusPx = animatedBottomCorner.coerceAtLeast(0.dp).toPx()
                                .coerceAtMost(minOf(size.height, size.width / 2f))
                            val bottomY = size.height - half
                            if (seamRadiusPx > half && size.width > 2f * seamRadiusPx) {
                                // 底部圆弧接缝：左右圆弧 + 中间直线，与底角同一套几何。
                                val seamPath = Path().apply {
                                    moveTo(half, bottomY - seamRadiusPx)
                                    arcTo(
                                        rect = Rect(
                                            half,
                                            bottomY - 2f * seamRadiusPx,
                                            2f * seamRadiusPx - half,
                                            bottomY,
                                        ),
                                        startAngleDegrees = 180f,
                                        sweepAngleDegrees = 90f,
                                        forceMoveTo = false,
                                    )
                                    lineTo(size.width - seamRadiusPx, bottomY)
                                    arcTo(
                                        rect = Rect(
                                            size.width - 2f * seamRadiusPx + half,
                                            bottomY - 2f * seamRadiusPx,
                                            size.width - half,
                                            bottomY,
                                        ),
                                        startAngleDegrees = 270f,
                                        sweepAngleDegrees = 90f,
                                        forceMoveTo = false,
                                    )
                                }
                                drawPath(path = seamPath, color = seamColor, style = Stroke(width = strokePx))
                            } else {
                                drawLine(
                                    color = seamColor,
                                    start = Offset(0f, bottomY),
                                    end = Offset(size.width, bottomY),
                                    strokeWidth = strokePx,
                                )
                            }
                        }
                    }
                } else {
                    Modifier
                },
            )
            .then(
                if (isMobilePhoneBar) {
                    Modifier.pointerInput(swipeThresholdPx, horizontalSwipeThresholdPx) {
                        val touchSlop = viewConfiguration.touchSlop
                        awaitEachGesture {
                            val down = awaitFirstDown(
                                requireUnconsumed = false,
                                pass = PointerEventPass.Initial,
                            )
                            var totalDx = 0f
                            var totalDy = 0f
                            var verticalTriggered = false
                            var horizontalLocked = false
                            var hapticsArmed = false
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    if (verticalTriggered || horizontalLocked) {
                                        change.consume()
                                    }
                                    if (horizontalLocked) {
                                        if (abs(totalDx) >= horizontalSwipeThresholdPx) {
                                            if (!hapticsArmed) haptics.perform(CpHaptic.Tick)
                                            if (totalDx < 0f) currentOnSkipNext() else currentOnSkipPrev()
                                        }
                                        mobileSwipeScope.launch {
                                            mobileSwipeOffsetX.animateTo(0f, mobileSwipeResetSpec)
                                        }
                                    }
                                    break
                                }
                                val delta = change.position - change.previousPosition
                                totalDx += delta.x
                                totalDy += delta.y
                                if (!verticalTriggered && !horizontalLocked) {
                                    when {
                                        totalDy < -swipeThresholdPx &&
                                            abs(totalDy) > abs(totalDx) * 1.2f -> {
                                            verticalTriggered = true
                                            change.consume()
                                            haptics.perform(CpHaptic.Tick)
                                            currentOnClick()
                                        }
                                        abs(totalDx) > touchSlop &&
                                            abs(totalDx) > abs(totalDy) * 1.25f -> {
                                            horizontalLocked = true
                                            change.consume()
                                        }
                                    }
                                } else if (verticalTriggered) {
                                    change.consume()
                                } else if (horizontalLocked) {
                                    change.consume()
                                    val visualOffset = (totalDx * 0.45f)
                                        .coerceIn(-horizontalSwipeMaxDragPx, horizontalSwipeMaxDragPx)
                                    mobileSwipeScope.launch { mobileSwipeOffsetX.snapTo(visualOffset) }
                                    val armed = abs(totalDx) >= horizontalSwipeThresholdPx
                                    if (armed != hapticsArmed) {
                                        hapticsArmed = armed
                                        if (armed) haptics.perform(CpHaptic.Tick)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Modifier
                },
            )
            .miniPlayerMouseWheel { deltaY ->
                if (desktop && SeekAvailability.isSeekable(state.durationMs, state.isLocalizing)) {
                    val basePosition = wheelSeekTarget ?: state.positionMs
                    val target = miniPlayerWheelSeekTarget(
                        positionMs = basePosition,
                        durationMs = state.durationMs,
                        deltaY = deltaY,
                    )
                    if (target != basePosition) {
                        wheelSeekTarget = target
                        wheelSeekJob?.cancel()
                        wheelSeekJob = wheelSeekScope.launch {
                            delay(350)
                            AppModel.playback.seekTo(target)
                            delay(1_500)
                            if (wheelSeekTarget == target) wheelSeekTarget = null
                        }
                    }
                }
            }
            .then(
                if (desktop || isTablet) {
                    Modifier.sharedBounds(
                        sharedContentState = rememberSharedContentState(key = "player-container"),
                        animatedVisibilityScope = animatedVisibilityScope,
                        boundsTransform = CpMotion.PlayerSharedBoundsTransform,
                        zIndexInOverlay = 0f,
                        clipInOverlayDuringTransition = OverlayClip(currentShape),
                    )
                } else {
                    Modifier
                },
            )
            .cpLiquidGlass(
                preset = if (isEdgeDocked) LiquidGlassPreset.Chrome else LiquidGlassPreset.Floating,
                shape = currentShape,
                includeScene = true,
                // 手机端关掉 sheen：白色斜向高光扫在卡片顶边时，与底栏本体
                // 叠出偏白过渡带；桌面/平板保留（原有渲染不变）。
                sheenEnabled = desktop || isTabletFloating,
            ),
        color = miniBarSurfaceColor,
        tonalElevation = 0.dp,
        shadowElevation = when (presentation) {
            MiniPlayerPresentation.DesktopDocked,
            MiniPlayerPresentation.MobileDocked -> 0.dp
            MiniPlayerPresentation.DesktopFloating -> if (isDark) 10.dp else 8.dp
            MiniPlayerPresentation.TabletFloating -> if (isDark) 8.dp else 6.dp
            else -> if (isDark) 6.dp else 4.dp
        },
        border = when {
            isEdgeDocked -> null
            LocalLiquidGlassEnabled.current -> rememberLiquidGlassBorder(LiquidGlassPreset.Floating)
            useTonalFloatingPill -> BorderStroke(
                width = 1.dp,
                color = MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.24f else 0.18f),
            )
            else -> BorderStroke(width = 1.dp, brush = glassBorderBrush)
        },
    ) {
        Column {
                if (isDesktopDocked) {
                    // 桌面贴边融合模式顶部分隔线：与 DesktopSidebar 右下 6dp 外壳内角对称衔接，
                    // 从「侧栏宽度 + 6dp」起步，侧栏折叠/展开时逐帧联动。
                    val liveSidebarInset = with(density) {
                        DesktopShell.sidebarOccupiedWidthPx.toDp()
                    }
                    val topRuleInset = computeDesktopDockedRuleStartInset(liveSidebarInset)
                    val desktopDividerColor = shellOutlineVariant.copy(
                        alpha = when {
                            pureBlack -> 0.28f
                            isDark -> 0.16f
                            else -> 0.20f
                        },
                    )
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .padding(start = topRuleInset.coerceAtLeast(0.dp))
                            .background(desktopDividerColor),
                    )
                }
                // 「一起听」条：只在已经在房间里时绘制（见 ListenTogetherStrip 的 KDoc）。
                // 放在小播放器**内部**而不是宿主上：两个宿主共用本组件，一处改动即覆盖
                // 三个 tab 与所有路由页；而且尾留白量的是本组件的实测高度，加在这里
                // 留白会自动跟着变，不会出现「条把列表最后一行压住」。
                ListenTogetherStrip()

                val isFavorite by AppModel.currentFavoriteFlow.collectAsState()
                val qualityLevel by AppModel.playbackQualityFlow.collectAsState()

                if (desktop) {
                    MiniPlayerDesktopBar(
                        state = state,
                        isFavorite = isFavorite,
                        qualityLevel = qualityLevel,
                        isDocked = isDesktopDocked,
                        cover = {
                            MiniCover(
                                track = track,
                                hideCover = hideCover,
                                coverCorner = coverCorner,
                                coverShape = coverShape,
                                isPlaying = state.isPlaying,
                                animatedVisibilityScope = animatedVisibilityScope,
                                size = 48.dp,
                                contentScale = ContentScale.Crop,
                            )
                        },
                        info = {
                            MiniTrackInfo(
                                track = track,
                                isPlaying = state.isPlaying,
                                lyricText = secondLineText,
                                titleStyle = MaterialTheme.typography.titleSmall,
                                secondLineStyle = MaterialTheme.typography.bodySmall,
                                animatedVisibilityScope = animatedVisibilityScope,
                                // 桌面底栏过长歌词允许跑马灯（与手机端一致响应用户诉求）
                                secondLineEmphasized = true,
                            )
                        },
                        onTogglePlay = onTogglePlay,
                        onSkipPrev = onSkipPrev,
                        onSkipNext = onSkipNext,
                        // 以下动作直接走 AppModel：它们与播放页里同名按钮是**同一个动作**，
                        // 再经宿主转发一遍只会多两处可能漂移的接线。
                        onShuffle = { AppModel.playback.toggleShuffle() },
                        onRepeat = { AppModel.playback.setRepeatMode(state.repeatMode.next()) },
                        onLike = { AppModel.toggleFavoriteOf(track.id) },
                        onVolumeChange = { AppModel.playback.setVolume(it) },
                        onQualityChange = AppModel::setPlaybackQuality,
                        onQueue = { showQueueSheet = true },
                        onMore = { moreSheets.showMoreMenu = true },
                    )
                } else {
                    // 手机悬浮态：底栏收起时横内边距 12 → 16dp（让开圆角）、竖内边距 10 → 7dp（收成一颗轻 pill）。
                    // 旧实现是 `isMobileCapsule` 整块换一套 padding，滑到阈值处卡片高度会突然掉 6dp。
                    val rowModifier = when {
                        isMobileFloating -> Modifier.fillMaxWidth().padding(
                            horizontal = animatedInnerHorizontalPadding.coerceAtLeast(0.dp),
                            vertical = lerp(10.dp, 7.dp, floatingMorph),
                        )
                        isTabletFloating -> Modifier.fillMaxWidth().padding(
                            start = animatedInnerHorizontalPadding.coerceAtLeast(0.dp),
                            end = (animatedInnerHorizontalPadding - 4.dp).coerceAtLeast(0.dp),
                            top = 10.dp,
                            bottom = 6.dp,
                        )
                        isMobileDocked -> Modifier.fillMaxWidth().padding(
                            start = animatedInnerHorizontalPadding.coerceAtLeast(0.dp),
                            end = animatedInnerHorizontalPadding.coerceAtLeast(0.dp),
                            top = 10.dp,
                            bottom = 6.dp,
                        )
                        else -> Modifier.fillMaxWidth().padding(
                            horizontal = animatedInnerHorizontalPadding.coerceAtLeast(0.dp),
                            vertical = 10.dp,
                        )
                    }
                    Row(
                        rowModifier.graphicsLayer {
                            if (isMobilePhoneBar) {
                                translationX = mobileSwipeOffsetX.value
                            }
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MiniCover(
                            track = track,
                            hideCover = hideCover,
                            coverCorner = coverCorner,
                            coverShape = coverShape,
                            isPlaying = state.isPlaying,
                            animatedVisibilityScope = animatedVisibilityScope,
                            size = if (isTabletFloating) 44.dp else 48.dp,
                            contentScale = ContentScale.Crop,
                        )
                        BoxWithConstraints(
                            when {
                                isTabletFloating -> Modifier.weight(1f).padding(start = 10.dp, end = 6.dp)
                                isMobileDocked -> Modifier.weight(1f).padding(horizontal = 12.dp)
                                else -> Modifier.weight(1f).padding(horizontal = 8.dp)
                            },
                        ) {
                            val stableWidth = rememberStableTrackInfoWidth(
                                track = track,
                                lyrics = state.lyrics,
                                maxLimit = maxWidth,
                                titleStyle = MaterialTheme.typography.titleSmall,
                                lyricStyle = MaterialTheme.typography.bodySmall,
                            )
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.widthIn(max = stableWidth)) {
                                    MiniTrackInfo(
                                        track = track,
                                        isPlaying = state.isPlaying,
                                        lyricText = secondLineText,
                                        titleStyle = MaterialTheme.typography.titleSmall,
                                        secondLineStyle = MaterialTheme.typography.bodySmall,
                                        animatedVisibilityScope = animatedVisibilityScope,
                                        secondLineEmphasized = true,
                                        lyricHighlight = true,
                                        titleColor = if (useTonalFloatingPill) tonalPillInk else MaterialTheme.colorScheme.onSurface,
                                        subtitleColor = if (useTonalFloatingPill) tonalPillSubInk else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                            }
                        }
                        val actionBtnSize = if (isTabletFloating) 34.dp else 40.dp
                        val actionIconSize = if (isTabletFloating) 20.dp else 24.dp
                        // 主按钮跟着形态一起长：贴底后手指落点更宽松，中间过程连续插值，不会跳尺寸。
                        val playBtnSize by animateDpAsState(
                            targetValue = when {
                                isMobileFloating -> lerp(42.dp, 46.dp, floatingMorph)
                                isMobileDocked -> 42.dp
                                isTabletFloating -> 38.dp
                                else -> 42.dp
                            },
                            animationSpec = CpMotion.spatial(),
                            label = "miniPlayerPlayButtonSize",
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (isMobileDocked) 6.dp else 4.dp),
                        ) {
                            if (isTabletFloating) {
                                MiniBarIconButton(
                                    icon = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = if (isFavorite) s.player.unlike else s.player.like,
                                    onClick = { AppModel.toggleFavoriteOf(track.id) },
                                    active = isFavorite,
                                    size = actionBtnSize,
                                    iconSize = 18.dp,
                                )
                            }
                            CpPlayPauseButton(
                                isPlaying = state.isPlaying,
                                onClick = onTogglePlay,
                                size = playBtnSize,
                                isLoading = state.isBuffering,
                            )
                            // 下一首**始终在**：旧胶囊态会把它整块撤掉，收到底栏那一刻按钮凭空消失，
                            // 是那次「变换」里最显眼的一处硬切。形态变了、动作不该变。
                            MiniBarIconButton(
                                icon = Icons.Rounded.SkipNext,
                                contentDescription = s.player.nextTrack,
                                onClick = onSkipNext,
                                size = actionBtnSize,
                                iconSize = actionIconSize,
                                tint = if (useTonalFloatingPill) tonalPillInk else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }

                if (desktop) {
                    CpMinimalSeekBar(
                        positionMs = wheelSeekTarget ?: state.positionMs,
                        durationMs = state.durationMs,
                        onSeek = { AppModel.playback.seekTo(it) },
                        enabled = state.durationMs > 0L && !state.isLocalizing,
                        trackKey = track.id,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(20.dp)
                            .padding(horizontal = if (isDesktopDocked) 16.dp else 16.dp),
                    )
                    if (isDesktopDocked) {
                        Spacer(Modifier.height(2.dp))
                    }
                } else {
                    // 进度条**始终在**（旧胶囊态会整块撤掉它）：它是这颗卡片上最该被读到的一行，
                    // 底栏收起时连同它一起消失，等于「同一块界面在中途换了内容」。
                    CpLinearProgress(
                        progress = progress,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = animatedProgressHorizontalPadding.coerceAtLeast(0.dp))
                            .padding(bottom = animatedDockedProgressBottomPadding.coerceAtLeast(0.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = if (useTonalFloatingPill) {
                            tonalPillInk.copy(alpha = 0.16f)
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0.12f else 0.08f)
                        },
                    )
                }
                val errorText = state.error
                if (!errorText.isNullOrBlank()) {
                    // 底栏主播放器的报错是用户能看到的唯一失败原因，截成一行会丢掉
                    // 后半段（通常是具体的 HTTP 状态 / 解码器名）。两行仍能贴住底栏高度。
                    CpText(
                        errorText,
                        Modifier.fillMaxWidth().padding(
                            horizontal = if (isMobileDocked) {
                                animatedInnerHorizontalPadding.coerceAtLeast(16.dp)
                            } else {
                                16.dp
                            },
                            vertical = 2.dp,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                    )
                }
                if (isMobileDocked && mobileDockedMetrics.effectiveBottomInset > 0.dp) {
                    Spacer(Modifier.height(mobileDockedMetrics.effectiveBottomInset))
                }
            }
        }

    // 弹层挂在卡片**外面**：ModalBottomSheet 自己带一层 scrim 与独立窗口，
    // 塞进带 onClick 的 Surface 里会让它的点击落到底栏的「展开播放页」上。
    if (showQueueSheet) {
        // 与 PlayerMoreSheets 同一条纪律：控制器只在这一分支里解析 ——
        // 离屏渲染 / preview 环境没有后端，急切求值会让整个组件不可组合。
        val controller = AppModel.playback
        val scope = rememberCoroutineScope()
        val aiConfig by cp.player.core.ai.AiConfigManager.instance.configFlow.collectAsState()
        val queueContinuing by AppModel.queueContinueLoadingFlow.collectAsState()
        val queueContinueEnabled = aiConfig.isFeatureEnabled(cp.player.core.ai.AiFeatureId.QUEUE_CONTINUE)
        QueueBottomSheet(
            queue = state.queue,
            currentIndex = state.currentIndex,
            onPlayAt = { index -> scope.launch { controller.playAt(index) } },
            onRemove = { index -> scope.launch { controller.removeQueueItem(index) } },
            onMove = { from, to -> scope.launch { controller.moveQueueItem(from, to) } },
            onClear = { scope.launch { controller.clearQueue() } },
            onClose = { showQueueSheet = false },
            onContinueListening = if (queueContinueEnabled) ({ AppModel.continueListeningWithAi() }) else null,
            isContinuingListening = queueContinuing,
            autoContinueEnabled = aiConfig.queueContinueAuto,
            onToggleAutoContinue = if (queueContinueEnabled) ({ AppModel.toggleQueueContinueAuto() }) else null,
        )
    }
    if (desktop) {
        PlayerMoreSheets(state = state, sheets = moreSheets)
    }
}

/**
 * 当前应展示的那一行「副标题」：有逐行歌词就用当前这句，否则退回歌手名。
 *
 * 抽出来是因为桌面 / 手机两套排布都要用；判定规则（含歌词偏移补偿）只此一份。
 */
private fun currentLyricLine(state: PlaybackUiState): String {
    val trackId = state.currentTrack?.id.orEmpty()
    val lyricOffset = if (trackId.isNotBlank()) LyricOffsetManager.getOffset(trackId) else 0L
    val effectivePos = state.positionMs + lyricOffset
    val success = state.lyrics as? LyricsState.Success ?: return ""
    if (success.lines.isEmpty()) return ""
    val line = success.lines.lastOrNull { !it.isBackground && effectivePos >= it.time }
        ?: success.lines.firstOrNull { !it.isBackground }
        ?: success.lines.first()
    return line.text.trim().ifEmpty { line.translation?.trim().orEmpty() }
}

// =====================================================================
// 桌面底栏：左 / 中 / 右 三区
// =====================================================================

/**
 * 桌面底部迷你播放器的**版式本体**（无 `SharedTransitionScope`、无 AppModel 依赖，
 * 封面与曲目信息以 slot 传入）—— 便于 `ImageComposeScene` 离屏核对各窗口宽度下的排布。
 *
 * ## 三区怎么分
 *
 * 中区（走带）**必须**在视觉中心：它是这一屏的主控件，窗口一拉宽就看见按钮往右漂，
 * 会以为布局错位。所以宽度足够时左区和右区**等权**（[MiniZoneThreshold] 以上），
 * 右区内容靠 `CenterEnd` 贴边 —— 这样中区正好落在整条底栏的中线上。
 *
 * 左区里真正显示歌名的那块**有上限**（[MINI_INFO_MAX_WIDTH]）：1280 / 1920 下如果让它
 * 一路吃掉剩余宽度，歌名与「喜欢」之间会空出一大片，而歌名又永远滚不起来 ——
 * 那正是「左边控制最大显示范围」要解决的问题。超出的部分交给 [CpText] 的跑马灯 /
 * 悬停浮出（见 `CpTextReveal`），而不是把整行拉长。
 *
 * 宽度分档只做一件事：窄到 560dp 以下就收掉音质文字（只留一个图标甚至整块收起）。
 * 音量**不占常驻宽度** —— 点击才浮出滑杆弹层，见 [MiniVolumeControl]。
 */
private val MINI_INFO_MAX_WIDTH = 460.dp

/**
 * 底栏小按钮的边长。
 *
 * 音量弹层的锚点偏移要按「按钮高」算（见 [MiniVolumeControl]），所以抽成常量 ——
 * 两处各写一个 `32.dp` 的话，哪天按钮改大，弹层就会压到按钮上。
 */
private val MiniBarButtonSize = 32.dp

/**
 * 左右等权（中区严格居中）的宽度下限。
 *
 * 取 760dp 而不是「窗口最小宽度 900dp」：这里量的是**底栏内部**的可用宽度
 * （窗口宽 - 两侧留白 - 底栏内边距），900dp 的窗口到这一层只剩 ~860dp。
 * 760 之下左右各只剩 < 294dp，右区那一排（队列 + 音量 + 音质 + 更多，约 168dp；
 * 音量收进弹层后省下了一条 84dp 的滑轨）
 * 就会把左区挤到只剩两个字，此时宁可让中区偏一点，也要保住歌名的可读宽度。
 */
private val MiniZoneThreshold = 760.dp

@Composable
internal fun MiniPlayerDesktopBar(
    state: PlaybackUiState,
    isFavorite: Boolean,
    qualityLevel: String,
    cover: @Composable () -> Unit,
    info: @Composable () -> Unit,
    onTogglePlay: () -> Unit,
    onSkipPrev: () -> Unit,
    onSkipNext: () -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    onLike: () -> Unit,
    onQueue: () -> Unit,
    onMore: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onQualityChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    isDocked: Boolean = false,
) {
    val s = cpStrings()
    BoxWithConstraints(
        modifier = modifier.fillMaxWidth().padding(
            start = if (isDocked) 16.dp else 12.dp,
            end = if (isDocked) 16.dp else 12.dp,
            top = if (isDocked) 8.dp else 4.dp,
            bottom = if (isDocked) 2.dp else 4.dp,
        ),
    ) {
        // 桌面窗口最窄 900dp；这一档只在「侧栏把宽度吃掉」时才会命中。
        // 音量不再占常驻横向空间（点击才浮出弹层），所以只剩音质这一档。
        val showQualityChip = maxWidth >= 560.dp
        val centeredTransport = maxWidth >= MiniZoneThreshold
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // ── 左区：封面 + 曲目信息（80% 稳态限宽）+ 右对齐固定位置的收藏按钮 ──
            //
            // 收藏（喜欢）按钮通过 Spacer(weight(1f)) 右对齐锚定在左区最右侧，
            // 永久固定不动（不随单句歌词或歌名长短发生哪怕 1 像素位移）；
            // 文本区域最大宽度由 [rememberStableTrackInfoWidth] 计算出的稳态宽度控制：
            // - 未显示歌词：完整显示作者与歌名，不截断；
            // - 有歌词：按标题与全部歌词的 80% 分位数定宽，极端长歌词平滑滚动。
            BoxWithConstraints(Modifier.weight(1f)) {
                val maxTextWidth = (maxWidth - 48.dp - 12.dp - 16.dp - MiniBarButtonSize)
                    .coerceAtLeast(0.dp)
                    .coerceAtMost(MINI_INFO_MAX_WIDTH)
                val track = state.currentTrack
                val stableWidth = if (track != null) {
                    rememberStableTrackInfoWidth(
                        track = track,
                        lyrics = state.lyrics,
                        maxLimit = maxTextWidth,
                        titleStyle = MaterialTheme.typography.titleSmall,
                        lyricStyle = MaterialTheme.typography.bodySmall,
                    )
                } else maxTextWidth
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    cover()
                    Box(
                        modifier = Modifier
                            .padding(start = 12.dp)
                            .widthIn(max = stableWidth),
                    ) {
                        info()
                    }
                    Spacer(Modifier.weight(1f))
                    MiniBarIconButton(
                        icon = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = if (isFavorite) s.player.unlike else s.player.like,
                        onClick = onLike,
                        active = isFavorite,
                    )
                }
            }

            Spacer(Modifier.width(10.dp))

            // ── 中区：M3E 播控胶囊（随机 / 上一首 / 播放 / 下一首 / 循环）──
            Surface(
                shape = CircleShape,
                color = if (isDocked) {
                    Color.Transparent
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.42f)
                },
            ) {
                Row(
                    modifier = Modifier.padding(
                        horizontal = if (isDocked) 0.dp else 6.dp,
                        vertical = if (isDocked) 0.dp else 3.dp,
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    MiniBarIconButton(
                        icon = Icons.Rounded.Shuffle,
                        contentDescription = s.player.shuffle,
                        onClick = onShuffle,
                        active = state.shuffleEnabled,
                    )
                    MiniBarIconButton(
                        icon = Icons.Rounded.SkipPrevious,
                        contentDescription = s.player.previousTrack,
                        onClick = onSkipPrev,
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                    CpPlayPauseButton(
                        isPlaying = state.isPlaying,
                        onClick = onTogglePlay,
                        size = 40.dp,
                        isLoading = state.isBuffering,
                    )
                    MiniBarIconButton(
                        icon = Icons.Rounded.SkipNext,
                        contentDescription = s.player.nextTrack,
                        onClick = onSkipNext,
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                    MiniBarIconButton(
                        icon = if (state.repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        contentDescription = s.player.repeat,
                        onClick = onRepeat,
                        active = state.repeatMode != RepeatMode.OFF,
                    )
                }
            }

            Spacer(Modifier.width(10.dp))

            // ── 右区：队列 / 音量 / 音质 / 更多 ──
            if (centeredTransport) {
                // 与左区等权、内容贴右：中区因此落在整条底栏的中线上。
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    MiniRightCluster(
                        state = state,
                        qualityLevel = qualityLevel,
                        showQualityChip = showQualityChip,
                        onQueue = onQueue,
                        onMore = onMore,
                        onVolumeChange = onVolumeChange,
                        onVolumeWheel = { deltaY ->
                            onVolumeChange(miniPlayerWheelVolume(state.volume, deltaY))
                        },
                        onQualityChange = onQualityChange,
                    )
                }
            } else {
                MiniRightCluster(
                    state = state,
                    qualityLevel = qualityLevel,
                    showQualityChip = showQualityChip,
                    onQueue = onQueue,
                    onMore = onMore,
                    onVolumeChange = onVolumeChange,
                        onVolumeWheel = { deltaY ->
                            onVolumeChange(miniPlayerWheelVolume(state.volume, deltaY))
                        },
                    onQualityChange = onQualityChange,
                )
            }
        }
    }
}

/** 右区那一排：队列、音量（点击浮出滑杆）、音质、更多。 */
@Composable
private fun MiniRightCluster(
    state: PlaybackUiState,
    qualityLevel: String,
    showQualityChip: Boolean,
    onQueue: () -> Unit,
    onMore: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onVolumeWheel: (Float) -> Unit,
    onQualityChange: (String) -> Unit,
) {
    val s = cpStrings()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        MiniBarIconButton(
            icon = Icons.AutoMirrored.Rounded.QueueMusic,
            contentDescription = s.player.queue,
            onClick = onQueue,
        )
        MiniVolumeControl(
            volume = state.volume,
            onVolumeChange = onVolumeChange,
            onVolumeWheel = onVolumeWheel,
        )
        if (showQualityChip) {
            QualityMenuChip(level = qualityLevel, onSelect = onQualityChange)
        }
        MiniBarIconButton(
            icon = Icons.Rounded.MoreVert,
            contentDescription = s.player.more,
            onClick = onMore,
        )
    }
}

/**
 * 底栏的小图标按钮：**静止时没有任何底色**，hover / press 反馈统一用 M3 自带 ripple。
 *
 * 以前这里自己给 hover 加一层薄底色，而 `Surface(onClick)` 还会叠一层 ripple 状态层，
 * 同一控件出现两种悬停样式；自定义底色动画又用弹簧，先深后浅地闪一下。现在只保留
 * 激活态（随机 / 循环 / 已收藏）的主色图标，不给按钮常驻底色。
 */
@Composable
private fun MiniBarIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = MiniBarButtonSize,
    iconSize: Dp = 18.dp,
    active: Boolean = false,
    tint: Color? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val containerColor by animateColorAsState(
        targetValue = if (active) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
        } else {
            Color.Transparent
        },
        animationSpec = CpMotion.effectsFast(),
        label = "miniBarBtnBg",
    )
    val iconTint by animateColorAsState(
        targetValue = when {
            active -> MaterialTheme.colorScheme.onSecondaryContainer
            tint != null -> tint
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = CpMotion.effectsFast(),
        label = "miniBarBtnTint",
    )
    Surface(
        onClick = onClick,
        modifier = modifier
            .size(size)
            .cpPressScale(interactionSource, pressedScale = 0.90f),
        shape = CircleShape,
        color = containerColor,
        interactionSource = interactionSource,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(iconSize),
                tint = iconTint,
            )
        }
    }
}

/**
 * 底栏的音量：**点一下才浮出滑杆**。
 *
 * 为什么不再常驻一条滑轨：底栏的横向空间是要留给歌名的 —— 一条 84dp 的滑轨
 * 等于永久借走两个字的位置，而音量是**偶尔才动一次**的参数。收进弹层后，
 * 静默状态下这颗按钮和其它小按钮一样只占 32dp。
 *
 * 图标本身就表达当前音量（静音 / 中低 / 偏高），**不再承担静音动作** ——
 * 那颗键的位置现在是「打开滑杆」，静音挪进弹层里，两个动作就不会抢同一个手势。
 *
 * 读的是 [PlaybackUiState.volume]（用户设定值，不是淡入淡出期间的瞬时音量）——
 * 与桌面播放页那条音量条同一个事实源，两处互相看得见。
 */
@Composable
private fun MiniVolumeControl(
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    onVolumeWheel: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    var expanded by remember { mutableStateOf(false) }
    val muted = volume <= 0.001f
    val icon = when {
        muted -> Icons.AutoMirrored.Rounded.VolumeOff
        volume < 0.5f -> Icons.AutoMirrored.Rounded.VolumeDown
        else -> Icons.AutoMirrored.Rounded.VolumeUp
    }
    Box(modifier.miniPlayerMouseWheel(handleConsumed = true, onScroll = onVolumeWheel)) {
        MiniBarIconButton(
            icon = icon,
            contentDescription = s.player.volume,
            onClick = { expanded = true },
            active = expanded || muted,
        )
        if (expanded) {
            // 锚点只有按钮那么大（[MiniBarButtonSize]）。用 `BottomEnd` 让弹层的
            // **右下角**贴住按钮的右下角，再整体上移「按钮高 + 8dp」⇒ 弹层稳定落在
            // 底栏**上方**、右边缘与音量键对齐。关键在于这个偏移只跟**按钮**高度有关，
            // 与弹层自身宽高无关 —— 后者随字号 / 语言变，拿它算偏移就会错位。
            val lift = with(LocalDensity.current) { (MiniBarButtonSize + 8.dp).roundToPx() }
            Popup(
                alignment = Alignment.BottomEnd,
                offset = IntOffset(0, -lift),
                onDismissRequest = { expanded = false },
                // clippingEnabled = false：桌面端 Popup 是独立窗口，关掉钳制后才能
                // 伸出底栏 / 主窗口边界而不被裁掉（与 [CpContextMenu] 同一处理）。
                properties = PopupProperties(focusable = true, clippingEnabled = false),
            ) {
                MiniVolumePopupCard(volume = volume, onVolumeChange = onVolumeChange)
            }
        }
    }
}

/**
 * 音量弹层的**本体**。
 *
 * 独立成函数是为了能离屏核对：桌面端 `Popup` 是另一个窗口，`ImageComposeScene`
 * 里抓不到它 —— 版式出图直接渲染这张卡片，量的就是用户看到的那块。
 */
@Composable
internal fun MiniVolumePopupCard(
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    // 记住「静音前是多少」：点静音键要能回到原音量，而不是回到 100%。
    var lastNonZero by remember { mutableStateOf(if (volume > 0.05f) volume else 1f) }
    SideEffect { if (volume > 0.05f) lastNonZero = volume }
    val muted = volume <= 0.001f
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.largeIncreased,
        color = cpSheetSurface(),
        tonalElevation = 0.dp,
        shadowElevation = 8.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
    ) {
        Row(
            modifier = Modifier.padding(start = 6.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MiniBarIconButton(
                icon = if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = if (muted) s.player.unmute else s.player.mute,
                onClick = { onVolumeChange(if (muted) lastNonZero else 0f) },
                active = muted,
            )
            Slider(
                value = volume,
                onValueChange = onVolumeChange,
                valueRange = 0f..1f,
                modifier = Modifier.width(148.dp),
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = cpNestedSurface(),
                ),
            )
            CpText(
                // 数字用 ASCII 百分号：跟着数值走，不需要翻译。
                text = "${(volume * 100).roundToInt()}%",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                modifier = Modifier.widthIn(min = 34.dp),
            )
        }
    }
}

// =====================================================================
// 两套排布共用的小块
// =====================================================================

/** 底栏封面：有图就画图，没图走全应用统一的 Expressive 占位（见 [CpCoverPlaceholder]）。 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SharedTransitionScope.MiniCover(
    track: TrackSummary,
    hideCover: Boolean,
    coverCorner: Dp,
    coverShape: androidx.compose.ui.graphics.Shape,
    isPlaying: Boolean,
    animatedVisibilityScope: androidx.compose.animation.AnimatedVisibilityScope,
    size: Dp,
    contentScale: ContentScale,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .size(size)
            .coverFlightTarget(CoverFlight.TARGET_MINI, coverCorner)
            .graphicsLayer { alpha = if (hideCover) 0f else 1f },
    ) {
        CpArtworkImage(
            request = rememberCoverImageRequest(track.coverUrl, targetPx = 128),
            contentDescription = null,
            contentScale = contentScale,
            placeholderCorner = coverCorner,
            modifier = Modifier.fillMaxSize()
                .sharedBounds(
                    sharedContentState = rememberSharedContentState(key = "cover-${track.id}"),
                    animatedVisibilityScope = animatedVisibilityScope,
                    boundsTransform = CpMotion.PlayerSharedBoundsTransform,
                    zIndexInOverlay = 1f,
                    clipInOverlayDuringTransition = OverlayClip(coverShape),
                )
                .clip(coverShape),
        )
        // 「正在响」标记：与列表项里那颗均衡器**完全同款**。
        // 有它在，用户余光扫到底栏就知道还在放，不必去读播放/暂停按钮的图标。
        //
        // **常驻**（不再 `if (isPlaying)`）：播放中是跳动的三根棒，暂停时
        // 塌成三个点 —— 「当前这首」与「它在放还是停着」两件事都一眼可读。
        // 暂停态是静态绘制，不挂无限动画，所以常驻不等于常驻开销。
        CpPlayingEqualizer(
            modifier = Modifier.align(Alignment.BottomStart).padding(3.dp),
            isPlaying = isPlaying,
        )
    }
}

/**
 * 底栏的曲目信息（标题 + 副标题）。
 *
 * 标题一行是**焦点位**：溢出即跑马灯（[CpText.emphasized]），暂停时停住 ——
 * 画面跟着声音一起停。`basicMarquee` 只把无限宽约束发给子节点、自己上报的仍是父级
 * 给的受限尺寸，所以挂在它外面的 `sharedBounds` 量到的 bounds 不受影响
 * （守卫测试见 `CpTextMarqueeTest`）。
 *
 * @param lyricText 当前歌词行；非空时作为副标题并（在手机排布下）用主色。
 * @param secondLineEmphasized 副标题是否也允许跑马灯。桌面上为 false ⇒ 降级为悬停浮出。
 * @param lyricHighlight 副标题是歌词时是否用主色；桌面底栏与手机底栏的既有观感不同，
 *   这里显式区分而不是让两处各写一遍。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SharedTransitionScope.MiniTrackInfo(
    track: TrackSummary,
    isPlaying: Boolean,
    lyricText: String,
    titleStyle: TextStyle,
    secondLineStyle: TextStyle,
    animatedVisibilityScope: androidx.compose.animation.AnimatedVisibilityScope,
    secondLineEmphasized: Boolean,
    lyricHighlight: Boolean = true,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    subtitleColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier: Modifier = Modifier,
) {
    val isTransitionRunning = animatedVisibilityScope.transition.isRunning
    val isShowingArtist = lyricText.isBlank()
    Column(modifier, verticalArrangement = Arrangement.Center) {
        CpText(
            text = track.name,
            style = titleStyle,
            maxLines = 1,
            color = titleColor,
            emphasized = true,
            // 暂停或转场期间停住不滚：避免 sharedBounds 过渡期间字形横向滑出裁切。
            marqueeEnabled = isPlaying && !isTransitionRunning,
            modifier = Modifier.sharedBounds(
                sharedContentState = rememberSharedContentState(key = "title-${track.id}"),
                animatedVisibilityScope = animatedVisibilityScope,
                boundsTransform = CpMotion.PlayerSharedBoundsTransform,
                resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.Fit, Alignment.CenterStart),
                zIndexInOverlay = 1f,
            )
        )
        CpText(
            text = lyricText.ifBlank { track.artist },
            style = secondLineStyle,
            maxLines = 1,
            color = if (lyricHighlight && !isShowingArtist) {
                MaterialTheme.colorScheme.primary
            } else {
                subtitleColor
            },
            emphasized = secondLineEmphasized,
            marqueeEnabled = isPlaying && !isTransitionRunning,
            modifier = if (isShowingArtist) {
                Modifier.sharedBounds(
                    sharedContentState = rememberSharedContentState(key = "artist-${track.id}"),
                    animatedVisibilityScope = animatedVisibilityScope,
                    boundsTransform = CpMotion.PlayerSharedBoundsTransform,
                    resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.Fit, Alignment.CenterStart),
                    zIndexInOverlay = 1f,
                )
            } else {
                Modifier
            },
        )
    }
}

/**
 * 稳态曲目信息宽度计算器。
 *
 * 为保证底栏「收藏」按钮与各控制按钮位置绝对稳定、不随当前播放到的单句歌词长短而抖动，
 * 此处对当前曲目的整套文本环境进行稳态宽度测算：
 *
 * 1. 未显示歌词（无歌词 / 纯音乐 / 加载中 / 歌词行全空）：
 *    宽度完整容下标题与作者：max(measure(title), measure(artist))。
 * 2. 有歌词状态：
 *    遍历整首歌所有有效歌词行，取第 80 百分位长度（P80），并与标题宽度取 max：
 *    max(measure(title), lyricP80Width)。
 *    - 80% 的歌词行小于等于此长度，静态靠左清晰呈现，不触发滚动；
 *    - 超过此长度的极端长歌词行在当前宽度限制下触发跑马灯平滑滚动；
 *    - 无论播放到哪一句，计算出的宽度在单曲生命周期内完全恒定，保证外部容器稳定不动。
 */
@Composable
internal fun rememberStableTrackInfoWidth(
    track: TrackSummary,
    lyrics: LyricsState,
    maxLimit: Dp,
    titleStyle: TextStyle,
    lyricStyle: TextStyle,
    minLimit: Dp = 60.dp,
): Dp {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current

    return remember(track.id, lyrics, maxLimit, titleStyle, lyricStyle) {
        with(density) {
            val titleWidth = textMeasurer.measure(track.name, titleStyle).size.width.toDp()

            val success = lyrics as? LyricsState.Success
            val validLines = success?.lines?.mapNotNull { line ->
                val text = line.text.trim().ifEmpty { line.translation?.trim().orEmpty() }
                text.ifBlank { null }
            }.orEmpty()

            val effectiveMax = maxLimit.coerceAtLeast(0.dp)
            val effectiveMin = minLimit.coerceAtMost(effectiveMax)

            if (validLines.isEmpty()) {
                // 状态一：未显示歌词，完整显示作者/标题
                val artistWidth = textMeasurer.measure(track.artist, lyricStyle).size.width.toDp()
                maxOf(titleWidth, artistWidth).coerceIn(effectiveMin, effectiveMax)
            } else {
                // 状态二：有歌词，计算全部歌词大约平均的 80% 长度（第 80 百分位数）
                val sortedLyricWidths = validLines
                    .map { text -> textMeasurer.measure(text, lyricStyle).size.width.toDp() }
                    .sorted()

                val p80Index = ((sortedLyricWidths.size - 1) * 0.8f).roundToInt()
                val lyricP80Width = sortedLyricWidths.getOrElse(p80Index) { 0.dp }

                maxOf(titleWidth, lyricP80Width).coerceIn(effectiveMin, effectiveMax)
            }
        }
    }
}
