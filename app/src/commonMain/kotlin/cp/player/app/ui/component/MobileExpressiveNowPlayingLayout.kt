package cp.player.app.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.ui.feedback.CpHaptic
import cp.player.app.ui.feedback.LocalCpHaptics
import cp.player.app.ui.model.MobilePlayerCustomConfig
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpTypography
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.theme.parsePlayerTitle
import cp.player.app.ui.util.MergedPlayMode
import cp.player.app.ui.util.SeekAvailability
import cp.player.app.ui.util.formatTimeMs
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.app.ui.util.resolveMergedPlayMode
import cp.player.core.lyrics.RubyText
import cp.player.core.music.ArtistSummary
import cp.player.core.music.TrackSummary
import cp.player.core.playback.PlaybackUiState
import cp.player.core.playback.RepeatMode
import cp.player.core.util.currentTimeMillis
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * 手机端 Expressive 播放页的响应式尺寸与上下动态边距参数。
 *
 * 所有纵向参数基于扣除系统栏安全区后的 `safeHeight / fontScale` 连续插值，
 * 避免在窄矮屏上溢出裁切，同时在修长屏上为顶栏与底栏留出呼吸感。
 */
internal data class ExpressiveLayoutMetrics(
    val safeWidth: Dp,
    val safeHeight: Dp,
    val fontScale: Float,
    val heightFraction: Float,
    val widthFraction: Float,
    val compact: Boolean,
    val narrow: Boolean,
    val horizontalPadding: Dp,
    val topOuterPadding: Dp,
    val topBarBottomPadding: Dp,
    val topButtonSize: Dp,
    val topBarGap: Dp,
    val bottomTopPadding: Dp,
    val bottomOuterPadding: Dp,
    val controlsGap: Dp,
    val transportHeight: Dp,
    val modeBarHeight: Dp,
    val lyricsBarTopPadding: Dp,
    val lyricsBarBottomPadding: Dp,
)

internal fun computeExpressiveLayoutMetrics(
    safeWidth: Dp,
    safeHeight: Dp,
    fontScale: Float = 1f,
): ExpressiveLayoutMetrics {
    val normalizedFontScale = fontScale.coerceIn(1f, 1.35f)
    val effectiveHeight = (safeHeight.value / normalizedFontScale).dp
    val heightFraction = ((effectiveHeight - 560.dp) / (880.dp - 560.dp)).coerceIn(0f, 1f)
    val widthFraction = ((safeWidth - 320.dp) / (440.dp - 320.dp)).coerceIn(0f, 1f)
    val compact = effectiveHeight < 680.dp || fontScale > 1.25f
    val narrow = safeWidth < 360.dp
    val horizontalPadding = when {
        safeWidth < 360.dp -> 16.dp
        safeWidth < 400.dp -> 20.dp
        safeWidth < 440.dp -> 24.dp
        else -> CpSpacing.playerHorizontal
    }
    return ExpressiveLayoutMetrics(
        safeWidth = safeWidth,
        safeHeight = safeHeight,
        fontScale = fontScale,
        heightFraction = heightFraction,
        widthFraction = widthFraction,
        compact = compact,
        narrow = narrow,
        horizontalPadding = horizontalPadding,
        topOuterPadding = lerp(4.dp, 20.dp, heightFraction),
        topBarBottomPadding = lerp(6.dp, 14.dp, heightFraction),
        topButtonSize = if (narrow) 40.dp else 44.dp,
        topBarGap = if (narrow) 8.dp else 10.dp,
        bottomTopPadding = lerp(4.dp, 12.dp, heightFraction),
        bottomOuterPadding = lerp(8.dp, 28.dp, heightFraction),
        controlsGap = lerp(8.dp, 18.dp, heightFraction),
        transportHeight = lerp(60.dp, 76.dp, heightFraction),
        modeBarHeight = lerp(50.dp, 58.dp, heightFraction),
        lyricsBarTopPadding = lerp(4.dp, 10.dp, heightFraction),
        lyricsBarBottomPadding = lerp(8.dp, 24.dp, heightFraction),
    )
}

/**
 * M3 Expressive 表现力移动端播放版式（与原仿 AM 版式共用同一 [ModernPlayerScreenContent] 宿主）。
 *
 * 特点：
 * - 顶栏精简为收起钮 + 曲目抬头（三段式时缩成三个点）+ 2 键连通操作组，把低频动作收纳进底部「更多」抽屉；
 * - 支持单页经典/海报双舞台切换，或开启「三段式左右滑动」在「歌词 · 播放 · 评论/队列」间空间纵深横滑；
 *   三段式的歌词页**不再**放曲目速览行 —— 整页留给歌词本身；
 * - 底部走带加宽中央播放/暂停键，模式坞将随机与循环合并为单枚循环切换钮，并支持可开关的微幅 M3E 波浪进度条。
 */
@Composable
internal fun MobileExpressiveNowPlayingLayout(
    state: PlaybackUiState,
    positionFlow: Flow<Long>? = null,
    initialPositionMs: Long = state.positionMs,
    config: MobilePlayerCustomConfig,
    lyricsExpanded: Boolean,
    threePanePage: Int = 1,
    onThreePanePageChange: (Int) -> Unit = {},
    supportsComments: Boolean = false,
    onBack: () -> Unit,
    onToggleLyrics: () -> Unit,
    onToggleTranslation: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onLike: () -> Unit,
    onArtistClick: ((ArtistSummary) -> Unit)?,
    onQueue: () -> Unit,
    onComments: (() -> Unit)? = null,
    onCast: (() -> Unit)? = null,
    onMore: () -> Unit,
    onSongInfoAndQuality: (() -> Unit)? = null,
    onTogglePosterMode: (() -> Unit)? = null,
    onShuffle: (() -> Unit)? = null,
    onRepeat: (() -> Unit)? = null,
    onCyclePlayMode: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    contentModifier: Modifier = Modifier,
    dismissGesture: Modifier = Modifier,
    artworkModifier: Modifier = Modifier,
    titleModifier: Modifier = Modifier,
    artistModifier: Modifier = Modifier,
    isImmersive: Boolean = false,
    onToggleImmersive: () -> Unit = {},
    onImmersiveChange: (Boolean) -> Unit = {},
    isTransitionRunning: Boolean = false,
    lyricsContent: @Composable (Modifier) -> Unit,
    commentsContent: (@Composable (Modifier) -> Unit)? = null,
    queueContent: (@Composable (Modifier) -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val s = cpStrings()
    val haptics = LocalCpHaptics.current
    val scope = rememberCoroutineScope()
    val threePaneMode = config.threePaneEnabled
    val isLyricsViewActive = if (threePaneMode) threePanePage == 0 else lyricsExpanded
    var lastInteractionTime by remember { mutableLongStateOf(currentTimeMillis()) }

    LaunchedEffect(
        isLyricsViewActive,
        isImmersive,
        lastInteractionTime,
        config.lyricsImmersiveEnabled,
        config.lyricsImmersiveTimeoutSeconds,
    ) {
        if (!isLyricsViewActive || !config.lyricsImmersiveEnabled || isImmersive) {
            return@LaunchedEffect
        }
        val timeoutMs = config.lyricsImmersiveTimeoutSeconds.coerceIn(2, 15) * 1000L
        while (true) {
            val elapsed = currentTimeMillis() - lastInteractionTime
            val remaining = timeoutMs - elapsed
            if (remaining <= 0L) {
                onImmersiveChange(true)
                break
            }
            delay(remaining.coerceAtLeast(100L))
        }
    }

    val immersiveInteractionModifier = if (isLyricsViewActive && config.lyricsImmersiveEnabled) {
        Modifier.pointerInput(isImmersive) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                    lastInteractionTime = currentTimeMillis()
                    if (isImmersive) {
                        onImmersiveChange(false)
                        event.changes.forEach { it.consume() }
                    }
                }
            }
        }
    } else Modifier

    val resolvedCyclePlayMode: (() -> Unit)? = when {
        onCyclePlayMode != null -> onCyclePlayMode
        onRepeat != null || onShuffle != null -> {
            {
                when (resolveMergedPlayMode(state.repeatMode, state.shuffleEnabled)) {
                    MergedPlayMode.SEQUENTIAL -> onRepeat?.invoke()
                    MergedPlayMode.REPEAT_ALL -> onRepeat?.invoke()
                    MergedPlayMode.REPEAT_ONE -> {
                        onRepeat?.invoke()
                        onRepeat?.invoke()
                        onShuffle?.invoke()
                    }
                    MergedPlayMode.SHUFFLE -> {
                        onShuffle?.invoke()
                        if (state.repeatMode == RepeatMode.ALL) {
                            onRepeat?.invoke()
                            onRepeat?.invoke()
                        }
                    }
                }
            }
        }
        else -> null
    }

    Box(
        modifier,
        contentAlignment = Alignment.TopCenter,
    ) {
        // ⚠️ BoxWithConstraints 必须放在 contentModifier（含 systemBars）内层，
        // 否则测到的是未扣状态栏/导航栏的屏幕总高，compact 与上下动态边距会失真。
        BoxWithConstraints(
            contentModifier.widthIn(max = CpSpacing.playerMaxWidth).fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) {
            val metrics = computeExpressiveLayoutMetrics(
                safeWidth = maxWidth,
                safeHeight = maxHeight,
                fontScale = LocalDensity.current.fontScale,
            )
            val track = state.currentTrack
            val topTonalColor = colors.onSurface.copy(alpha = 0.11f)
            val pagerState = if (threePaneMode) {
                rememberPagerState(initialPage = threePanePage.coerceIn(0, 2)) { 3 }
            } else null

            if (pagerState != null) {
                LaunchedEffect(pagerState.currentPage) {
                    if (pagerState.currentPage != threePanePage) {
                        onThreePanePageChange(pagerState.currentPage)
                    }
                }
                LaunchedEffect(threePanePage) {
                    val target = threePanePage.coerceIn(0, 2)
                    if (pagerState.currentPage != target) {
                        pagerState.animateScrollToPage(target)
                    }
                }
            }

            Column(
                Modifier.fillMaxSize()
                    .padding(horizontal = metrics.horizontalPadding)
                    .then(immersiveInteractionModifier),
            ) {
                // ── M3E 顶栏：收起圆钮 + 中央曲目抬头（三段式时换成三个点）+ 精简 2 键操作组 ──
                AnimatedVisibility(
                    visible = !isImmersive,
                    enter = fadeIn(CpMotion.effects()) + expandVertically(CpMotion.spatial()),
                    exit = fadeOut(CpMotion.effects()) + shrinkVertically(CpMotion.spatial()),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = metrics.topOuterPadding, bottom = metrics.topBarBottomPadding)
                            .then(dismissGesture),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(metrics.topBarGap),
                    ) {
                        val collapseInteraction = remember { MutableInteractionSource() }
                        Surface(
                            onClick = onBack,
                            modifier = Modifier
                                .size(metrics.topButtonSize)
                                .cpPressScale(collapseInteraction, pressedScale = 0.90f)
                                .semantics { contentDescription = s.player.collapse }
                                .testTag("player-collapse"),
                            shape = CircleShape,
                            color = topTonalColor,
                            contentColor = colors.onSurface,
                            interactionSource = collapseInteraction,
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = s.player.collapse,
                                    modifier = Modifier.size(if (metrics.narrow) 22.dp else 24.dp),
                                )
                            }
                        }

                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (threePaneMode && pagerState != null) {
                                ExpressiveThreePaneDots(
                                    currentPage = pagerState.currentPage,
                                    supportsComments = supportsComments,
                                    onSelect = { page ->
                                        haptics.perform(CpHaptic.Tick)
                                        scope.launch { pagerState.animateScrollToPage(page) }
                                    },
                                )
                            } else {
                                val showHeaderTrack = track != null && (lyricsExpanded || !config.posterMode)
                                androidx.compose.animation.AnimatedVisibility(
                                    visible = showHeaderTrack,
                                    enter = fadeIn(CpMotion.effectsFast()),
                                    exit = fadeOut(CpMotion.effectsFast()),
                                ) {
                                    if (track != null) {
                                        TrackHeading(
                                            track = track,
                                            large = false,
                                            onArtistClick = onArtistClick,
                                            modifier = Modifier.fillMaxWidth(),
                                            titleModifier = titleModifier,
                                            artistModifier = artistModifier,
                                            marqueeEnabled = state.isPlaying && !isTransitionRunning,
                                        )
                                    }
                                }
                            }
                        }

                        val activePane = if (threePaneMode && pagerState != null) pagerState.currentPage else 1
                        val topActions = buildList {
                            when {
                                isLyricsViewActive -> {
                                    add(
                                        CpConnectedIconAction(
                                            icon = Icons.Rounded.Translate,
                                            contentDescription = s.player.translation,
                                            onClick = onToggleTranslation,
                                            selected = config.showTranslation,
                                        ),
                                    )
                                    if (isAndroidPlatform()) {
                                        add(
                                            CpConnectedIconAction(
                                                icon = if (isImmersive) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                                contentDescription = if (isImmersive) s.player.exitImmersive else s.player.immersive,
                                                onClick = onToggleImmersive,
                                                selected = isImmersive,
                                            ),
                                        )
                                    } else {
                                        add(
                                            CpConnectedIconAction(
                                                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                                                contentDescription = s.player.queue,
                                                onClick = onQueue,
                                            ),
                                        )
                                    }
                                }
                                threePaneMode && activePane == 2 -> {
                                    if (supportsComments) {
                                        add(
                                            CpConnectedIconAction(
                                                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                                                contentDescription = s.player.queue,
                                                onClick = onQueue,
                                            ),
                                        )
                                    }
                                }
                                else -> {
                                    if (onTogglePosterMode != null) {
                                        add(
                                            CpConnectedIconAction(
                                                icon = Icons.Rounded.AutoAwesome,
                                                contentDescription = s.player.togglePosterMode,
                                                onClick = onTogglePosterMode,
                                                selected = config.posterMode,
                                            ),
                                        )
                                    }
                                    add(
                                        CpConnectedIconAction(
                                            icon = Icons.AutoMirrored.Rounded.QueueMusic,
                                            contentDescription = s.player.queue,
                                            onClick = onQueue,
                                        ),
                                    )
                                }
                            }
                        }
                        if (topActions.isNotEmpty()) {
                            CpExpressiveConnectedIconCluster(
                                actions = topActions,
                                buttonSize = metrics.topButtonSize,
                                containerColor = topTonalColor,
                                selectedContainerColor = colors.primaryContainer,
                                contentColor = colors.onSurface,
                                selectedContentColor = colors.onPrimaryContainer,
                            )
                        } else {
                            Spacer(Modifier.size(metrics.topButtonSize))
                        }
                    }
                }

                if (track == null) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (!state.error.isNullOrBlank()) {
                            CpText(
                                state.error.orEmpty(), color = colors.error,
                                textAlign = TextAlign.Center, maxLines = 4,
                            )
                        } else {
                            CpLoadingIndicator(Modifier.size(32.dp))
                        }
                    }
                    return@Column
                }

                if (threePaneMode && pagerState != null) {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        beyondViewportPageCount = 1,
                    ) { page ->
                        val pageOffset = abs((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                            .coerceIn(0f, 1f)
                        val pageScale = 1f - pageOffset * 0.05f
                        val pageAlpha = 1f - pageOffset * 0.32f
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = pageScale
                                    scaleY = pageScale
                                    alpha = pageAlpha
                                },
                        ) {
                            when (page) {
                                0 -> {
                                    // 歌词页不再塞曲目速览行：顶栏三个点已经能回答「我在第几页」，
                                    // 多一行抬头的代价是整首歌词的可视行数少一行。整页留给歌词本身。
                                    Column(Modifier.fillMaxSize()) {
                                        Box(Modifier.weight(1f).fillMaxWidth()) {
                                            lyricsContent(Modifier.fillMaxSize().testTag("player-full-lyrics"))
                                        }
                                        AnimatedVisibility(
                                            visible = !isImmersive,
                                            enter = fadeIn(CpMotion.effects()) + expandVertically(CpMotion.spatial()),
                                            exit = fadeOut(CpMotion.effects()) + shrinkVertically(CpMotion.spatial()),
                                        ) {
                                            LyricsMinimalControlBar(
                                                state = state,
                                                positionFlow = positionFlow,
                                                initialPositionMs = initialPositionMs,
                                                onTogglePlay = onTogglePlay,
                                                onSeek = onSeek,
                                                onCollapseLyrics = { scope.launch { pagerState.animateScrollToPage(1) } },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = metrics.lyricsBarTopPadding, bottom = metrics.lyricsBarBottomPadding)
                                                    .testTag("player-transport"),
                                            )
                                        }
                                    }
                                }

                                1 -> {
                                    Column(Modifier.fillMaxSize()) {
                                        val stageEnterFade = CpMotion.effects<Float>()
                                        val stageEnterScale = CpMotion.spatial<Float>()
                                        val stageExitFade = CpMotion.effectsFast<Float>()
                                        val stageExitScale = CpMotion.spatialFast<Float>()
                                        AnimatedContent(
                                            targetState = config.posterMode,
                                            modifier = Modifier.weight(1f).fillMaxWidth(),
                                            transitionSpec = {
                                                (fadeIn(stageEnterFade) + scaleIn(stageEnterScale, initialScale = 0.96f)) togetherWith
                                                    (fadeOut(stageExitFade) + scaleOut(stageExitScale, targetScale = 0.98f))
                                            },
                                            label = "three-pane-player-stage",
                                        ) { isPoster ->
                                            if (isPoster) {
                                                EditorialPosterStage(
                                                    track = track,
                                                    state = state,
                                                    config = config,
                                                    positionFlow = positionFlow,
                                                    initialPositionMs = initialPositionMs,
                                                    metrics = metrics,
                                                    onToggleLyrics = { scope.launch { pagerState.animateScrollToPage(0) } },
                                                    onTogglePosterMode = onTogglePosterMode,
                                                    onArtistClick = onArtistClick,
                                                    onSkipNext = onSkipNext,
                                                    onSkipPrevious = onSkipPrevious,
                                                    dismissGesture = dismissGesture,
                                                    artworkModifier = artworkModifier,
                                                    titleModifier = titleModifier,
                                                    artistModifier = artistModifier,
                                                    swipeToSkipEnabled = false,
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            } else {
                                                ClassicCoverStage(
                                                    track = track,
                                                    state = state,
                                                    config = config,
                                                    positionFlow = positionFlow,
                                                    initialPositionMs = initialPositionMs,
                                                    metrics = metrics,
                                                    onToggleLyrics = { scope.launch { pagerState.animateScrollToPage(0) } },
                                                    onTogglePosterMode = onTogglePosterMode,
                                                    onSkipNext = onSkipNext,
                                                    onSkipPrevious = onSkipPrevious,
                                                    dismissGesture = dismissGesture,
                                                    artworkModifier = artworkModifier,
                                                    swipeToSkipEnabled = false,
                                                    showInlineHeading = true,
                                                    onArtistClick = onArtistClick,
                                                    titleModifier = titleModifier,
                                                    artistModifier = artistModifier,
                                                    marqueeEnabled = state.isPlaying && !isTransitionRunning,
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            }
                                        }

                                        ExpressivePlayerBottomDock(
                                            state = state,
                                            config = config,
                                            metrics = metrics,
                                            positionFlow = positionFlow,
                                            initialPositionMs = initialPositionMs,
                                            lyricsActive = false,
                                            onSeek = onSeek,
                                            onSkipPrevious = onSkipPrevious,
                                            onTogglePlay = onTogglePlay,
                                            onSkipNext = onSkipNext,
                                            onCyclePlayMode = resolvedCyclePlayMode,
                                            onLike = onLike,
                                            onMore = onMore,
                                            onLyricsClick = { scope.launch { pagerState.animateScrollToPage(0) } },
                                        )
                                    }
                                }

                                else -> {
                                    when {
                                        supportsComments && commentsContent != null -> {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .padding(bottom = metrics.bottomOuterPadding * 0.4f),
                                            ) {
                                                ExpressiveThreePaneTrackBanner(
                                                    track = track,
                                                    isPlaying = state.isPlaying && !isTransitionRunning,
                                                    onClick = { scope.launch { pagerState.animateScrollToPage(1) } },
                                                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                                                )
                                                commentsContent(Modifier.weight(1f).fillMaxWidth())
                                            }
                                        }
                                        queueContent != null -> {
                                            queueContent(Modifier.fillMaxSize())
                                        }
                                        else -> {
                                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                CpEmptyState(
                                                    title = s.player.tabComments,
                                                    message = s.player.commentsUnsupported,
                                                    icon = Icons.AutoMirrored.Rounded.Comment,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // ── 单页模式主舞台：三态切换（全屏歌词 / 经典封面+双行歌词 / M3E 大字海报+花型封面） ──
                    val stageKey = when {
                        lyricsExpanded -> 2
                        config.posterMode -> 1
                        else -> 0
                    }
                    val enterSlideSpec = CpMotion.spatial<IntOffset>()
                    val exitSlideSpec = CpMotion.spatialFast<IntOffset>()
                    val enterFadeSpec = CpMotion.effects<Float>()
                    val exitFadeSpec = CpMotion.effectsFast<Float>()
                    val enterScaleSpec = CpMotion.spatial<Float>()
                    val exitScaleSpec = CpMotion.spatialFast<Float>()

                    AnimatedContent(
                        targetState = stageKey,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        transitionSpec = {
                            val toLyrics = targetState == 2
                            val fromLyrics = initialState == 2
                            val enter = if (toLyrics || fromLyrics) {
                                fadeIn(enterFadeSpec) +
                                    slideInVertically(enterSlideSpec) { h -> if (toLyrics) h / 5 else -h / 5 } +
                                    scaleIn(enterScaleSpec, initialScale = 0.97f)
                            } else {
                                fadeIn(enterFadeSpec) + scaleIn(enterScaleSpec, initialScale = 0.96f)
                            }
                            val exit = if (toLyrics || fromLyrics) {
                                fadeOut(exitFadeSpec) +
                                    slideOutVertically(exitSlideSpec) { h -> if (toLyrics) -h / 6 else h / 6 } +
                                    scaleOut(exitScaleSpec, targetScale = 1.015f)
                            } else {
                                fadeOut(exitFadeSpec) + scaleOut(exitScaleSpec, targetScale = 0.98f)
                            }
                            (enter togetherWith exit using SizeTransform(clip = false))
                        },
                        label = "mobile-expressive-stage",
                    ) { mode ->
                        when (mode) {
                            2 -> {
                                Box(Modifier.fillMaxSize()) {
                                    lyricsContent(Modifier.fillMaxSize().testTag("player-full-lyrics"))
                                }
                            }

                            1 -> {
                                EditorialPosterStage(
                                    track = track,
                                    state = state,
                                    config = config,
                                    positionFlow = positionFlow,
                                    initialPositionMs = initialPositionMs,
                                    metrics = metrics,
                                    onToggleLyrics = onToggleLyrics,
                                    onTogglePosterMode = onTogglePosterMode,
                                    onArtistClick = onArtistClick,
                                    onSkipNext = onSkipNext,
                                    onSkipPrevious = onSkipPrevious,
                                    dismissGesture = dismissGesture,
                                    artworkModifier = artworkModifier,
                                    titleModifier = titleModifier,
                                    artistModifier = artistModifier,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }

                            else -> {
                                ClassicCoverStage(
                                    track = track,
                                    state = state,
                                    config = config,
                                    positionFlow = positionFlow,
                                    initialPositionMs = initialPositionMs,
                                    metrics = metrics,
                                    onToggleLyrics = onToggleLyrics,
                                    onTogglePosterMode = onTogglePosterMode,
                                    onSkipNext = onSkipNext,
                                    onSkipPrevious = onSkipPrevious,
                                    dismissGesture = dismissGesture,
                                    artworkModifier = artworkModifier,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }

                    // ── 底部控制区：歌词模式自动收成极简进度条+圆钮，主界面呈现雕塑感三键与精简模式坞 ──
                    AnimatedVisibility(
                        visible = !isImmersive,
                        enter = fadeIn(CpMotion.effects()) + expandVertically(CpMotion.spatial()),
                        exit = fadeOut(CpMotion.effects()) + shrinkVertically(CpMotion.spatial()),
                    ) {
                        if (lyricsExpanded) {
                            LyricsMinimalControlBar(
                                state = state,
                                positionFlow = positionFlow,
                                initialPositionMs = initialPositionMs,
                                onTogglePlay = onTogglePlay,
                                onSeek = onSeek,
                                onCollapseLyrics = onToggleLyrics,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = metrics.lyricsBarTopPadding, bottom = metrics.lyricsBarBottomPadding)
                                    .testTag("player-transport"),
                            )
                        } else {
                            ExpressivePlayerBottomDock(
                                state = state,
                                config = config,
                                metrics = metrics,
                                positionFlow = positionFlow,
                                initialPositionMs = initialPositionMs,
                                lyricsActive = lyricsExpanded,
                                onSeek = onSeek,
                                onSkipPrevious = onSkipPrevious,
                                onTogglePlay = onTogglePlay,
                                onSkipNext = onSkipNext,
                                onCyclePlayMode = resolvedCyclePlayMode,
                                onLike = onLike,
                                onMore = onMore,
                                onLyricsClick = onToggleLyrics,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 底部播控组合：进度条 + 雕塑感三键主走带 + 精简模式坞（合并播放模式 / 红心 / 更多 | 歌词）。
 */
@Composable
private fun ExpressivePlayerBottomDock(
    state: PlaybackUiState,
    config: MobilePlayerCustomConfig,
    metrics: ExpressiveLayoutMetrics,
    positionFlow: Flow<Long>?,
    initialPositionMs: Long,
    lyricsActive: Boolean,
    onSeek: (Long) -> Unit,
    onSkipPrevious: () -> Unit,
    onTogglePlay: () -> Unit,
    onSkipNext: () -> Unit,
    onCyclePlayMode: (() -> Unit)?,
    onLike: () -> Unit,
    onMore: () -> Unit,
    onLyricsClick: () -> Unit,
) {
    val s = cpStrings()
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = metrics.bottomTopPadding, bottom = metrics.bottomOuterPadding)
            .testTag("player-transport"),
        verticalArrangement = Arrangement.spacedBy(metrics.controlsGap),
    ) {
        PlayerTimeline(
            state = state,
            positionFlow = positionFlow,
            initialPositionMs = initialPositionMs,
            onSeek = onSeek,
            expressiveStyle = true,
            useWavy = config.useWavySeekBar,
            showLabels = !config.posterMode,
        )
        CpExpressiveTransportCluster(
            isPlaying = state.isPlaying,
            isBuffering = state.isBuffering,
            onPrevious = onSkipPrevious,
            onTogglePlay = onTogglePlay,
            onNext = onSkipNext,
            compact = metrics.compact,
            buttonHeight = metrics.transportHeight,
            modifier = Modifier.testTag("player-play-pause"),
        )
        state.error?.takeIf(String::isNotBlank)?.let { error ->
            CpText(
                error, modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodySmall,
                color = colors.error, textAlign = TextAlign.Center,
                maxLines = 3,
            )
        }
        val playMode = resolveMergedPlayMode(state.repeatMode, state.shuffleEnabled)
        val modeSegments = buildList {
            if (onCyclePlayMode != null) {
                add(
                    CpModeBarSegment(
                        active = playMode != MergedPlayMode.SEQUENTIAL,
                        icon = when (playMode) {
                            MergedPlayMode.REPEAT_ONE -> Icons.Rounded.RepeatOne
                            MergedPlayMode.SHUFFLE -> Icons.Rounded.Shuffle
                            MergedPlayMode.REPEAT_ALL, MergedPlayMode.SEQUENTIAL -> Icons.Rounded.Repeat
                        },
                        contentDescription = when (playMode) {
                            MergedPlayMode.REPEAT_ONE -> s.player.repeatOne
                            MergedPlayMode.SHUFFLE -> s.player.shuffle
                            MergedPlayMode.REPEAT_ALL -> s.player.repeatAll
                            MergedPlayMode.SEQUENTIAL -> s.player.repeatOff
                        },
                        onClick = onCyclePlayMode,
                    ),
                )
            }
            add(
                CpModeBarSegment(
                    active = state.isFavorite,
                    icon = if (state.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = if (state.isFavorite) s.player.unlike else s.player.like,
                    onClick = onLike,
                ),
            )
            add(
                CpModeBarSegment(
                    active = false,
                    icon = Icons.Rounded.MoreHoriz,
                    contentDescription = s.player.more,
                    onClick = onMore,
                ),
            )
        }
        CpPlayerModeBar(
            segments = modeSegments,
            trailingIcon = Icons.Rounded.Lyrics,
            trailingContentDescription = s.player.lyricsExpand,
            onTrailingClick = onLyricsClick,
            trailingActive = lyricsActive,
            height = metrics.modeBarHeight,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("player-lyrics-toggle"),
        )
    }
}

/**
 * M3E 三段式顶栏页面指示器：**三个点**。
 *
 * 设计取舍：三段式顶栏中间只剩这么一点空间，旧实现（图标 + 文字胶囊，选中页展开）在
 * 360dp 宽屏上会把两侧的收起钮与动作簇挤成「两窄条」，而它承载的信息其实只有
 * 「当前位置 + 可去几页」。所以收成最朴素的点：
 *
 * - 未选中 = 5dp 圆点、`onSurfaceVariant` 32% 透明度；
 * - 选中 = 16dp 圆头短横、主题 primary；
 * - 触摸目标仍是 26×32dp 一枚，三个点整串只占 78dp，两侧按钮再也不会被压缩。
 */
@Composable
private fun ExpressiveThreePaneDots(
    currentPage: Int,
    supportsComments: Boolean,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    val colors = MaterialTheme.colorScheme
    // 文字只用于无障碍播报，视觉上不出现。
    val labels = remember(supportsComments, s) {
        listOf(
            s.player.tabLyrics,
            s.player.tabSong,
            if (supportsComments) s.player.tabComments else s.player.tabQueue,
        )
    }
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        labels.forEachIndexed { index, label ->
            val selected = currentPage == index
            val dotWidth by animateDpAsState(
                targetValue = if (selected) 16.dp else 5.dp,
                animationSpec = CpMotion.spatial(),
                label = "threePaneDotWidth$index",
            )
            val dotColor by animateColorAsState(
                targetValue = if (selected) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.32f),
                animationSpec = CpMotion.effectsFast(),
                label = "threePaneDotColor$index",
            )
            Box(
                modifier = Modifier
                    .size(width = 26.dp, height = 32.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Tab,
                        onClickLabel = s.player.switchToTab(label),
                        onClick = { onSelect(index) },
                    )
                    .semantics { contentDescription = s.player.switchToTab(label) },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .width(dotWidth)
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
            }
        }
    }
}

/**
 * 三段式「评论」子页面顶部的曲目速览胶囊：点按直接滑回主播放页。
 *
 * 只留给评论 / 队列页 —— 歌词页有整首歌词当上下文，多这一行只会少一行词。
 */
@Composable
private fun ExpressiveThreePaneTrackBanner(
    track: TrackSummary,
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        modifier = modifier.cpPressScale(interaction, pressedScale = 0.98f),
        shape = MaterialTheme.shapes.large,
        color = colors.onSurface.copy(alpha = 0.08f),
        border = BorderStroke(0.5.dp, colors.outlineVariant.copy(alpha = 0.16f)),
        interactionSource = interaction,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                modifier = Modifier.size(36.dp),
                shape = MaterialTheme.shapes.small,
                color = cpNestedSurface(),
            ) {
                CpArtworkImage(
                    request = rememberCoverImageRequest(track.coverUrl, targetPx = 128, placeholderBucketPx = 64),
                    contentDescription = track.album ?: track.name,
                    contentScale = ContentScale.Crop,
                    placeholderCorner = 8.dp,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Column(Modifier.weight(1f)) {
                CpText(
                    text = track.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurface,
                    maxLines = 1,
                    reveal = CpTextReveal.Marquee,
                    marqueeEnabled = isPlaying,
                )
                CpText(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    reveal = CpTextReveal.Marquee,
                    marqueeEnabled = isPlaying,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = s.player.backToPlayer,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun rememberExpressiveArtworkSwipe(
    trackId: String,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
): Pair<Animatable<Float, *>, Modifier> {
    val artworkSwipeX = remember { Animatable(0f) }
    val artworkScope = rememberCoroutineScope()
    val haptics = LocalCpHaptics.current
    val dismissHandler = LocalPlayerDismissHandler.current
    val density = LocalDensity.current
    val swipeThresholdPx = with(density) { 72.dp.toPx() }
    val maxSwipeOffsetPx = with(density) { 104.dp.toPx() }
    val flingVelocityPx = with(density) { 650.dp.toPx() }
    val currentSkipNext by rememberUpdatedState(onSkipNext)
    val currentSkipPrev by rememberUpdatedState(onSkipPrevious)
    val swipeReturnSpec = CpMotion.spatial<Float>()
    val modifier = Modifier.pointerInput(trackId, swipeThresholdPx) {
        val tracker = VelocityTracker()
        var totalDrag = 0f
        var armed = false
        detectHorizontalDragGestures(
            onDragStart = {
                tracker.resetTracking()
                totalDrag = 0f
                armed = false
            },
            onHorizontalDrag = { change, dragAmount ->
                if (dismissHandler?.isDragging == true) return@detectHorizontalDragGestures
                tracker.addPosition(change.uptimeMillis, change.position)
                change.consume()
                totalDrag += dragAmount
                val visualX = (totalDrag * 0.55f).coerceIn(-maxSwipeOffsetPx, maxSwipeOffsetPx)
                artworkScope.launch { artworkSwipeX.snapTo(visualX) }
                val nextArmed = abs(totalDrag) >= swipeThresholdPx
                if (nextArmed && !armed) {
                    armed = true
                    haptics.perform(CpHaptic.Tick)
                } else if (!nextArmed) {
                    armed = false
                }
            },
            onDragEnd = {
                val velocityX = runCatching { tracker.calculateVelocity().x }.getOrDefault(0f)
                val triggered = abs(totalDrag) >= swipeThresholdPx || abs(velocityX) >= flingVelocityPx
                if (triggered) {
                    if (!armed) haptics.perform(CpHaptic.Tick)
                    if (totalDrag < 0f || (totalDrag == 0f && velocityX < 0f)) {
                        currentSkipNext()
                    } else {
                        currentSkipPrev()
                    }
                }
                artworkScope.launch { artworkSwipeX.animateTo(0f, swipeReturnSpec) }
            },
            onDragCancel = {
                artworkScope.launch { artworkSwipeX.animateTo(0f, swipeReturnSpec) }
            },
        )
    }
    return artworkSwipeX to modifier
}

/** 经典大封面主舞台：大圆角封面 + 可选内嵌曲目抬头 + 双行同步歌词预览（点击直达全屏歌词）。 */
@Composable
private fun ClassicCoverStage(
    track: TrackSummary,
    state: PlaybackUiState,
    config: MobilePlayerCustomConfig,
    positionFlow: Flow<Long>?,
    initialPositionMs: Long,
    metrics: ExpressiveLayoutMetrics,
    onToggleLyrics: () -> Unit,
    onTogglePosterMode: (() -> Unit)?,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    dismissGesture: Modifier,
    artworkModifier: Modifier,
    swipeToSkipEnabled: Boolean = true,
    showInlineHeading: Boolean = false,
    onArtistClick: ((ArtistSummary) -> Unit)? = null,
    titleModifier: Modifier = Modifier,
    artistModifier: Modifier = Modifier,
    marqueeEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val (swipeX, rawSwipeMod) = rememberExpressiveArtworkSwipe(track.id, onSkipNext, onSkipPrevious)
    val swipeMod = if (swipeToSkipEnabled) rawSwipeMod else Modifier
    val maxSwipeOffsetPx = with(LocalDensity.current) { 104.dp.toPx() }
    val scale by animateFloatAsState(
        targetValue = if (state.isPlaying) 1f else 0.94f,
        animationSpec = CpMotion.spatialSlow(),
        label = "expressiveClassicArtScale",
    )
    BoxWithConstraints(
        modifier.padding(vertical = lerp(4.dp, 16.dp, metrics.heightFraction)),
        contentAlignment = Alignment.Center,
    ) {
        val effectiveCompact = metrics.compact || maxHeight < 290.dp
        val headingAllowance = if (showInlineHeading) {
            (54f * metrics.fontScale.coerceAtLeast(1f)).dp
        } else 0.dp
        val lyricsAllowance = if (effectiveCompact) {
            (48f * metrics.fontScale.coerceAtLeast(1f)).dp
        } else {
            (68f * metrics.fontScale.coerceAtLeast(1f)).dp
        }
        val gap = lerp(10.dp, 18.dp, metrics.heightFraction)
        val maxArtWidth = minOf(maxWidth, 384.dp)
        val minArtSize = minOf(maxArtWidth, (maxHeight * 0.45f).coerceAtLeast(64.dp), 120.dp)
        val artSize = minOf(
            maxArtWidth,
            (maxHeight - headingAllowance - lyricsAllowance - gap - 10.dp).coerceAtLeast(minArtSize),
        )
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            CpBufferingArtwork(
                buffering = state.isBuffering,
                shape = MaterialTheme.shapes.extraLarge,
                bufferingKey = track.id,
                modifier = Modifier
                    .size(artSize)
                    .graphicsLayer {
                        val dx = if (swipeToSkipEnabled) swipeX.value else 0f
                        scaleX = scale
                        scaleY = scale
                        translationX = dx
                        rotationZ = (dx / maxSwipeOffsetPx) * 2.5f
                        alpha = 1f - (abs(dx) / maxSwipeOffsetPx) * 0.22f
                    }
                    .then(artworkModifier)
                    .then(dismissGesture)
                    .then(swipeMod)
                    .then(if (onTogglePosterMode != null) Modifier.clickable(onClick = onTogglePosterMode) else Modifier)
                    .testTag("player-artwork"),
            ) {
                CpArtworkImage(
                    request = rememberCoverImageRequest(track.coverUrl, targetPx = 512, placeholderBucketPx = 128),
                    contentDescription = track.album ?: track.name,
                    contentScale = ContentScale.Crop,
                    placeholderCorner = 0.dp,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (showInlineHeading) {
                Spacer(Modifier.height(if (effectiveCompact) 8.dp else 12.dp))
                TrackHeading(
                    track = track,
                    large = !effectiveCompact,
                    onArtistClick = onArtistClick,
                    modifier = Modifier.fillMaxWidth(),
                    titleModifier = titleModifier,
                    artistModifier = artistModifier,
                    marqueeEnabled = marqueeEnabled,
                )
            }
            Spacer(Modifier.height(if (showInlineHeading) 6.dp else gap))
            ClassicInlineLyricsLeaf(
                state = state,
                config = config,
                positionFlow = positionFlow,
                initialPositionMs = initialPositionMs,
                compact = effectiveCompact,
                onClick = onToggleLyrics,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * 经典封面页的歌词叶：整首歌词的「一行逐字」预览（点击直达全屏歌词）。
 *
 * 逐字扫光、换行淡入与全屏歌词页、海报页共用同一个 [ExpressiveKaraokeLine]，
 * 三处不再是三种节奏。
 */
@Composable
private fun ClassicInlineLyricsLeaf(
    state: PlaybackUiState,
    config: MobilePlayerCustomConfig,
    positionFlow: Flow<Long>?,
    initialPositionMs: Long,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ExpressiveKaraokeLine(
        state = state,
        positionFlow = positionFlow,
        initialPositionMs = initialPositionMs,
        showTranslation = config.showTranslation,
        fontSize = config.lyricsFontSizeSp.coerceIn(14, 22).sp,
        maxLines = 1,
        compact = compact,
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
private fun EditorialPosterStage(
    track: TrackSummary,
    state: PlaybackUiState,
    config: MobilePlayerCustomConfig,
    positionFlow: Flow<Long>?,
    initialPositionMs: Long,
    metrics: ExpressiveLayoutMetrics,
    onToggleLyrics: () -> Unit,
    onTogglePosterMode: (() -> Unit)?,
    onArtistClick: ((ArtistSummary) -> Unit)?,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    dismissGesture: Modifier,
    artworkModifier: Modifier,
    titleModifier: Modifier,
    artistModifier: Modifier,
    swipeToSkipEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val titleInfo = remember(track.name) { parsePlayerTitle(track.name) }
    val versionTag = titleInfo.version.takeIf(String::isNotBlank)
    val (swipeX, rawSwipeMod) = rememberExpressiveArtworkSwipe(track.id, onSkipNext, onSkipPrevious)
    val swipeMod = if (swipeToSkipEnabled) rawSwipeMod else Modifier
    val maxSwipeOffsetPx = with(LocalDensity.current) { 104.dp.toPx() }
    val resolvedShapeIndex = rememberResolvedCoverShapeIndex(
        trackId = track.id,
        mode = config.coverShapeMode,
        fixedIndex = config.coverFixedShapeIndex,
    )

    BoxWithConstraints(
        modifier = modifier.then(dismissGesture),
        contentAlignment = Alignment.Center,
    ) {
        val stageHeightT = ((maxHeight - 260.dp) / (480.dp - 260.dp)).coerceIn(0f, 1f)
        val scaleT = minOf(metrics.widthFraction, stageHeightT)
        val tightVertical = maxHeight < 300.dp || metrics.fontScale > 1.25f
        // 标题只是舞台的点睛，不抢封面：字号封顶 34~54sp，行数据可用高度收敛到 2 行，
        // 再给一段高度预算（舞台的 28%）兜底——长标题最多在这个预算内降号，绝不把花型封面挤出舞台。
        val maxTitleFontSize = (34f + (54f - 34f) * scaleT).sp
        val minTitleFontSize = if (tightVertical || metrics.narrow) 18.sp else 21.sp
        val titleMaxLines = if (maxHeight < 340.dp) 2 else 3
        val titleHeightBudget = (maxHeight * 0.28f).coerceIn(44.dp, 168.dp)
        val widthArtFactor = if (metrics.narrow) 0.48f else 0.54f
        val maxArtCap = lerp(164.dp, 236.dp, scaleT)
        val minArtFloor = minOf(maxWidth * widthArtFactor, (maxHeight * 0.36f).coerceAtLeast(72.dp), 108.dp)
        val artSize = minOf(maxWidth * widthArtFactor, maxHeight * 0.44f, maxArtCap).coerceAtLeast(minArtFloor)
        val stageTopPad = lerp(2.dp, 10.dp, stageHeightT)
        val stageBottomPad = lerp(4.dp, 14.dp, stageHeightT)
        val minGapAboveLyrics = lerp(4.dp, 12.dp, stageHeightT)
        val minGapBelowLyrics = lerp(6.dp, 14.dp, stageHeightT)
        val denseMetadata = metrics.narrow || maxHeight < 310.dp

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 500.dp)
                .fillMaxHeight()
                .padding(top = stageTopPad, bottom = stageBottomPad),
        ) {
            // 上区：Sona 同款 TextAutoSize + CJK 平衡断行 Black 大字主标题
            BasicText(
                text = titleInfo.boldText,
                modifier = Modifier
                    .fillMaxWidth(0.95f)
                    .heightIn(max = titleHeightBudget)
                    .then(titleModifier)
                    .testTag("player-track-title"),
                style = MaterialTheme.typography.displayLarge.copy(
                    color = colors.primary,
                    fontWeight = FontWeight.Black,
                    lineHeight = TextUnit.Unspecified,
                    lineBreak = LineBreak.Heading,
                ),
                maxLines = titleMaxLines,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(
                    minFontSize = minTitleFontSize,
                    maxFontSize = maxTitleFontSize,
                    stepSize = 2.sp,
                ),
            )

            Spacer(Modifier.height(minGapAboveLyrics))
            Spacer(Modifier.weight(0.42f))

            // 中区：实时逐字卡拉OK歌词（独立叶子，与全屏歌词页共用同一套扫光与换行动效）
            ExpressiveKaraokeLine(
                state = state,
                positionFlow = positionFlow,
                initialPositionMs = initialPositionMs,
                showTranslation = config.showTranslation,
                fontSize = (16f + (21f - 16f) * scaleT).sp,
                maxLines = 2,
                minHeight = 0.dp,
                onClick = onToggleLyrics,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(minGapBelowLyrics))
            Spacer(Modifier.weight(0.58f))

            // 下区：左下元数据与时间码 + 右下有机花型变形封面
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(if (metrics.narrow) 10.dp else 12.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(if (denseMetadata) 3.dp else 5.dp),
                ) {
                    val badgeLabel = versionTag ?: state.sourceQualityLabel?.takeIf { it.isNotBlank() }
                    if (!badgeLabel.isNullOrBlank()) {
                        Surface(
                            shape = CircleShape,
                            color = colors.onSurface.copy(alpha = 0.12f),
                        ) {
                            CpText(
                                text = badgeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface.copy(alpha = 0.88f),
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                            )
                        }
                    }
                    TrackArtistText(
                        track = track,
                        onArtistClick = onArtistClick,
                        modifier = Modifier.then(artistModifier).testTag("player-track-artist"),
                        style = (if (denseMetadata) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium)
                            .copy(fontWeight = FontWeight.SemiBold),
                        color = colors.onSurface,
                        maxLines = 2,
                    )
                    track.album?.takeIf(String::isNotBlank)?.let { album ->
                        CpText(
                            text = album,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    PosterTimecodeLeaf(
                        state = state,
                        positionFlow = positionFlow,
                        initialPositionMs = initialPositionMs,
                        dense = denseMetadata,
                    )
                }

                CpTrackMorphArtwork(
                    trackKey = track.id,
                    isBuffering = state.isBuffering,
                    fixedPolygonIndex = resolvedShapeIndex,
                    modifier = Modifier
                        .size(artSize)
                        .graphicsLayer {
                            val dx = if (swipeToSkipEnabled) swipeX.value else 0f
                            translationX = dx
                            rotationZ = (dx / maxSwipeOffsetPx) * 4f
                            alpha = 1f - (abs(dx) / maxSwipeOffsetPx) * 0.22f
                        }
                        .then(artworkModifier)
                        .then(swipeMod)
                        .then(if (onTogglePosterMode != null) Modifier.clickable(onClick = onTogglePosterMode) else Modifier)
                        .testTag("player-artwork"),
                ) {
                    CpArtworkImage(
                        request = rememberCoverImageRequest(track.coverUrl, targetPx = 512, placeholderBucketPx = 128),
                        contentDescription = track.album ?: track.name,
                        contentScale = ContentScale.Crop,
                        placeholderCorner = 0.dp,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun PosterTimecodeLeaf(
    state: PlaybackUiState,
    positionFlow: Flow<Long>?,
    initialPositionMs: Long,
    dense: Boolean = false,
) {
    val positionMs = positionFlow?.let { flow ->
        flow.collectAsState(initial = initialPositionMs).value
    } ?: state.positionMs
    val duration = state.durationMs.coerceAtLeast(0L)
    val totalText = if (duration > 0L) formatTimeMs(duration) else SeekAvailability.UNKNOWN_DURATION_LABEL
    CpText(
        text = "${formatTimeMs(positionMs)} / $totalText",
        style = CpTypography.timecode(
            if (dense) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.titleMedium,
        ),
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
    )
}

/** 全屏歌词底部的极简播控条：左侧圆钮播放/暂停 + 中间纤细可拖进度条 + 右侧收起歌词按钮。 */
@Composable
private fun LyricsMinimalControlBar(
    state: PlaybackUiState,
    positionFlow: Flow<Long>?,
    initialPositionMs: Long,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onCollapseLyrics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    val colors = MaterialTheme.colorScheme
    val playInteraction = remember { MutableInteractionSource() }
    val collapseInteraction = remember { MutableInteractionSource() }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            onClick = onTogglePlay,
            modifier = Modifier
                .size(48.dp)
                .cpPressScale(playInteraction, pressedScale = 0.90f)
                .testTag("player-play-pause"),
            shape = CircleShape,
            color = colors.surfaceContainerHighest.copy(alpha = 0.85f),
            contentColor = colors.onSurface,
            interactionSource = playInteraction,
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (state.isBuffering) {
                    CpLoadingIndicator(Modifier.size(22.dp), color = colors.onSurface)
                } else {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = s.player.playOrPause(state.isPlaying),
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }

        LyricsCompactSliderLeaf(
            state = state,
            positionFlow = positionFlow,
            initialPositionMs = initialPositionMs,
            onSeek = onSeek,
            modifier = Modifier.weight(1f),
        )

        Surface(
            onClick = onCollapseLyrics,
            modifier = Modifier
                .size(42.dp)
                .cpPressScale(collapseInteraction, pressedScale = 0.90f)
                .testTag("player-lyrics-toggle"),
            shape = CircleShape,
            color = colors.primaryContainer,
            contentColor = colors.onPrimaryContainer,
            interactionSource = collapseInteraction,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Lyrics,
                    contentDescription = s.player.lyricsCollapse,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
    }
}

@Composable
private fun LyricsCompactSliderLeaf(
    state: PlaybackUiState,
    positionFlow: Flow<Long>?,
    initialPositionMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val positionMs = positionFlow?.let { flow ->
        flow.collectAsState(initial = initialPositionMs).value
    } ?: state.positionMs
    val duration = state.durationMs.coerceAtLeast(0L)
    CpExpressiveSlider(
        positionMs = positionMs,
        durationMs = duration,
        onSeek = onSeek,
        enabled = SeekAvailability.isSeekable(duration, state.isLocalizing),
        trackKey = state.currentTrack?.id,
        modifier = modifier.testTag("player-seek"),
    )
}
