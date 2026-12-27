package cp.player.app.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.ui.feedback.CpHaptic
import cp.player.app.ui.feedback.LocalCpHaptics
import cp.player.app.ui.model.MobilePlayerCustomConfig
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.util.MergedPlayMode
import cp.player.app.ui.util.resolveMergedPlayMode
import cp.player.core.music.ArtistSummary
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
    val heightFraction: Float,
    val compact: Boolean,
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
    val compact = effectiveHeight < 680.dp || fontScale > 1.25f
    val narrow = safeWidth < 360.dp
    val horizontalPadding = when {
        safeWidth < 332.dp -> 10.dp
        safeWidth < 360.dp -> 16.dp
        safeWidth < 400.dp -> 20.dp
        safeWidth < 440.dp -> 24.dp
        else -> CpSpacing.playerHorizontal
    }
    return ExpressiveLayoutMetrics(
        safeWidth = safeWidth,
        heightFraction = heightFraction,
        compact = compact,
        horizontalPadding = horizontalPadding,
        topOuterPadding = lerp(4.dp, 20.dp, heightFraction),
        topBarBottomPadding = lerp(6.dp, 14.dp, heightFraction),
        topButtonSize = CpSpacing.touchTarget,
        topBarGap = if (narrow) 4.dp else 8.dp,
        bottomTopPadding = lerp(4.dp, 12.dp, heightFraction),
        bottomOuterPadding = lerp(8.dp, 20.dp, heightFraction),
        controlsGap = lerp(6.dp, 14.dp, heightFraction),
        transportHeight = lerp(60.dp, 80.dp, heightFraction),
        modeBarHeight = lerp(48.dp, 56.dp, heightFraction),
        lyricsBarTopPadding = lerp(4.dp, 10.dp, heightFraction),
        lyricsBarBottomPadding = lerp(8.dp, 24.dp, heightFraction),
    )
}

/** 共享播放页，可在单页、三段式导航下使用海报或经典封面，并保留独立的歌词焦点。 */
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
            val topTonalColor = colors.surfaceContainerHigh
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
                    enter = CpMotion.immersiveBarEnter(fromTop = true),
                    exit = CpMotion.immersiveBarExit(fromTop = true),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = metrics.topOuterPadding, bottom = metrics.topBarBottomPadding)
                            .then(dismissGesture),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(metrics.topBarGap),
                        ) {
                            val collapseInteraction = remember { MutableInteractionSource() }
                            Surface(
                                onClick = onBack,
                                modifier = Modifier
                                    .size(metrics.topButtonSize)
                                    .cpPressScale(collapseInteraction, pressedScale = 0.90f)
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
                                        modifier = Modifier.size(24.dp),
                                    )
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
                            // 给双按钮一侧留出对称位置。空间不足时，优先保证三页切换的独立触控区域。
                            BoxWithConstraints(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.Center,
                            ) {
                                val startInset = if (topActions.size > 1) {
                                    (maxWidth - CpSpacing.touchTarget * 3).coerceIn(0.dp, metrics.topButtonSize)
                                } else 0.dp
                                when {
                                    threePaneMode && pagerState != null -> ExpressiveThreePaneDots(
                                        modifier = Modifier.padding(start = startInset),
                                        currentPage = pagerState.currentPage,
                                        currentPageOffsetFraction = pagerState.currentPageOffsetFraction,
                                        supportsComments = supportsComments,
                                        onSelect = { page ->
                                            haptics.perform(CpHaptic.Tick)
                                            scope.launch { pagerState.animateScrollToPage(page) }
                                        },
                                    )
                                    track != null && lyricsExpanded -> TrackHeading(
                                        track = track,
                                        large = false,
                                        onArtistClick = onArtistClick,
                                        modifier = Modifier.fillMaxWidth(),
                                        titleModifier = titleModifier,
                                        artistModifier = artistModifier,
                                        marqueeEnabled = state.isPlaying && !isTransitionRunning,
                                    )
                                    track != null -> CpText(
                                        modifier = Modifier.padding(start = startInset),
                                        text = if (state.isPlaying) s.home.nowPlaying else s.home.paused,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = colors.onSurfaceVariant,
                                        maxLines = 1,
                                    )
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

                // 两种导航共用封面、标题和歌手的布局。过渡时只让目标页持有共享元素。
                val playerStage: @Composable (Boolean, () -> Unit) -> Unit = { poster, expandLyrics ->
                    val active = poster == config.posterMode && (threePaneMode || !lyricsExpanded)
                    val art = if (active) artworkModifier else Modifier
                    val title = if (active) titleModifier else Modifier
                    val artist = if (active) artistModifier else Modifier
                    if (poster) {
                        EditorialPosterStage(
                            track = track,
                            state = state,
                            config = config,
                            positionFlow = positionFlow,
                            initialPositionMs = initialPositionMs,
                            metrics = metrics,
                            onToggleLyrics = expandLyrics,
                            onTogglePosterMode = onTogglePosterMode,
                            onArtistClick = onArtistClick,
                            onSkipNext = onSkipNext,
                            onSkipPrevious = onSkipPrevious,
                            dismissGesture = dismissGesture,
                            artworkModifier = art,
                            titleModifier = title,
                            artistModifier = artist,
                            swipeToSkipEnabled = !threePaneMode,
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
                            onToggleLyrics = expandLyrics,
                            onTogglePosterMode = onTogglePosterMode,
                            onSkipNext = onSkipNext,
                            onSkipPrevious = onSkipPrevious,
                            dismissGesture = dismissGesture,
                            artworkModifier = art,
                            swipeToSkipEnabled = !threePaneMode,
                            onArtistClick = onArtistClick,
                            titleModifier = title,
                            artistModifier = artist,
                            marqueeEnabled = state.isPlaying && !isTransitionRunning,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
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
                                            enter = CpMotion.immersiveBarEnter(fromTop = false),
                                            exit = CpMotion.immersiveBarExit(fromTop = false),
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
                                        AnimatedContent(
                                            targetState = config.posterMode,
                                            modifier = Modifier.weight(1f).fillMaxWidth(),
                                            transitionSpec = { CpMotion.stageSwitch() },
                                            label = "three-pane-player-stage",
                                        ) { isPoster ->
                                            playerStage(isPoster) {
                                                scope.launch { pagerState.animateScrollToPage(0) }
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

                    AnimatedContent(
                        targetState = stageKey,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        transitionSpec = {
                            // 歌词进/出走 Shared Axis Y，经典↔海报走 Fade Through 微缩放；
                            // 时长钉在 CpMotion 有界 tween 上，避免空间弹簧收尾拖尾。
                            val toLyrics = targetState == 2
                            val fromLyrics = initialState == 2
                            if (toLyrics || fromLyrics) {
                                CpMotion.lyricsFocus(expanding = toLyrics)
                            } else {
                                CpMotion.stageSwitch()
                            }
                        },
                        label = "mobile-expressive-stage",
                    ) { mode ->
                        when (mode) {
                            2 -> {
                                Box(Modifier.fillMaxSize()) {
                                    lyricsContent(Modifier.fillMaxSize().testTag("player-full-lyrics"))
                                }
                            }

                            else -> playerStage(mode == 1, onToggleLyrics)
                        }
                    }

                    // ── 底部控制区：歌词模式自动收成极简进度条+圆钮，主界面呈现雕塑感三键与精简模式坞 ──
                    AnimatedVisibility(
                        visible = !isImmersive,
                        enter = CpMotion.immersiveBarEnter(fromTop = false),
                        exit = CpMotion.immersiveBarExit(fromTop = false),
                    ) {
                        // 底栏随歌词展开/收起交叉过渡（完整走带 ↔ 极简条），高度变化被淡出/淡入掩盖。
                        AnimatedContent(
                            targetState = lyricsExpanded,
                            modifier = Modifier.fillMaxWidth(),
                            transitionSpec = { CpMotion.transportSwitch(toLyrics = targetState) },
                            label = "mobile-expressive-transport",
                        ) { lyricsActive ->
                        if (lyricsActive) {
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
}

// 底部播控坞、指示器与歌词控制条见 MobileExpressiveNowPlayingControls.kt
// 经典封面舞台与海报舞台见 MobileExpressiveNowPlayingStages.kt
