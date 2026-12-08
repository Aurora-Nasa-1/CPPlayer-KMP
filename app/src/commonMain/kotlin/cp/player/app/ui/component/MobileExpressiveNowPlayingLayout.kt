package cp.player.app.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.GraphicEq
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
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.ui.feedback.CpHaptic
import cp.player.app.ui.feedback.LocalCpHaptics
import cp.player.app.ui.model.MobilePlayerCustomConfig
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpTypography
import cp.player.app.ui.theme.containsKana
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.LyricOffsetManager
import cp.player.app.ui.util.SeekAvailability
import cp.player.app.ui.util.formatTimeMs
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.lyrics.RubyText
import cp.player.core.music.ArtistSummary
import cp.player.core.music.TrackSummary
import cp.player.core.playback.LyricsState
import cp.player.core.playback.PlaybackUiState
import cp.player.core.playback.RepeatMode
import cp.player.core.util.currentTimeMillis
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * M3 Expressive 表现力移动端播放版式（与原仿 AM 版式共用同一 [ModernPlayerScreenContent] 宿主）。
 *
 * 特点：
 * - 顶栏采用 M3E 连通图标按钮组（海报切换 / 音质与信息 / 播放队列）；
 * - 支持「经典大封面 + 双行同步歌词」与「大字报 + 逐字歌词 + 有机花型变形封面」双舞台无缝切换；
 * - 底部采用主/三色调互补的雕塑感三键走带 + 悬浮胶囊工具坞，展开全屏歌词时自动收拢为极简播控条。
 */
@Composable
internal fun MobileExpressiveNowPlayingLayout(
    state: PlaybackUiState,
    positionFlow: Flow<Long>? = null,
    initialPositionMs: Long = state.positionMs,
    config: MobilePlayerCustomConfig,
    lyricsExpanded: Boolean,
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
    onMore: () -> Unit,
    onSongInfoAndQuality: (() -> Unit)? = null,
    onTogglePosterMode: (() -> Unit)? = null,
    onShuffle: (() -> Unit)? = null,
    onRepeat: (() -> Unit)? = null,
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
) {
    val colors = MaterialTheme.colorScheme
    val s = cpStrings()
    val isZh = s.player.songInfo == "歌曲信息"
    var lastInteractionTime by remember { mutableLongStateOf(currentTimeMillis()) }

    LaunchedEffect(
        lyricsExpanded,
        isImmersive,
        lastInteractionTime,
        config.lyricsImmersiveEnabled,
        config.lyricsImmersiveTimeoutSeconds,
    ) {
        if (!lyricsExpanded || !config.lyricsImmersiveEnabled || isImmersive) {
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

    val immersiveInteractionModifier = if (lyricsExpanded && config.lyricsImmersiveEnabled) {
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

    BoxWithConstraints(
        modifier,
        contentAlignment = Alignment.TopCenter,
    ) {
        val compact = maxHeight < 700.dp || LocalDensity.current.fontScale > 1.25f
        val horizontalPadding = when {
            maxWidth < 380.dp -> 20.dp
            maxWidth < 440.dp -> 24.dp
            else -> CpSpacing.playerHorizontal
        }
        val track = state.currentTrack
        val topTonalColor = colors.onSurface.copy(alpha = 0.11f)

        Column(
            contentModifier.widthIn(max = CpSpacing.playerMaxWidth).fillMaxSize()
                .padding(horizontal = horizontalPadding)
                .then(immersiveInteractionModifier),
        ) {
            // ── M3E 顶栏：左侧收起圆钮 + 中间曲目抬头 + 右侧连通按钮组 ──
            AnimatedVisibility(
                visible = !isImmersive,
                enter = fadeIn(CpMotion.effects()) + expandVertically(CpMotion.spatial()),
                exit = fadeOut(CpMotion.effects()) + shrinkVertically(CpMotion.spatial()),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = if (compact) 6.dp else 10.dp, bottom = if (compact) 8.dp else 12.dp)
                        .then(dismissGesture),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val collapseInteraction = remember { MutableInteractionSource() }
                    Surface(
                        onClick = onBack,
                        modifier = Modifier
                            .size(44.dp)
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
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }

                    Box(Modifier.weight(1f)) {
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

                    val topActions = buildList {
                        if (lyricsExpanded) {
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
                            }
                        } else if (onTogglePosterMode != null) {
                            add(
                                CpConnectedIconAction(
                                    icon = Icons.Rounded.AutoAwesome,
                                    contentDescription = if (isZh) "切换花型海报模式" else "Toggle poster mode",
                                    onClick = onTogglePosterMode,
                                    selected = config.posterMode,
                                ),
                            )
                        }
                        if (onSongInfoAndQuality != null) {
                            add(
                                CpConnectedIconAction(
                                    icon = Icons.Rounded.GraphicEq,
                                    contentDescription = if (isZh) "音质与歌曲信息" else "Quality & Info",
                                    onClick = onSongInfoAndQuality,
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
                    CpExpressiveConnectedIconCluster(
                        actions = topActions,
                        buttonSize = 44.dp,
                        containerColor = topTonalColor,
                        selectedContainerColor = colors.primaryContainer,
                        contentColor = colors.onSurface,
                        selectedContentColor = colors.onPrimaryContainer,
                    )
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

            // ── 中区主舞台：三态切换（全屏歌词 / 经典封面+双行歌词 / M3E 大字海报+逐字歌词+花型封面） ──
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
                            compact = compact,
                            onToggleLyrics = onToggleLyrics,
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
                            compact = compact,
                            onToggleLyrics = onToggleLyrics,
                            onSkipNext = onSkipNext,
                            onSkipPrevious = onSkipPrevious,
                            dismissGesture = dismissGesture,
                            artworkModifier = artworkModifier,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }

            // ── 底部控制区：歌词模式自动收成极简进度条+圆钮，主界面呈现雕塑感三键与悬浮胶囊坞 ──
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
                            .padding(top = 8.dp, bottom = if (compact) 12.dp else 18.dp)
                            .testTag("player-transport"),
                    )
                } else {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = if (compact) 4.dp else 8.dp, bottom = if (compact) 12.dp else 20.dp)
                            .testTag("player-transport"),
                        verticalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 18.dp),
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
                            compact = compact,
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val dockActions = buildList {
                                if (onShuffle != null) {
                                    add(
                                        CpDockPillAction(
                                            icon = Icons.Rounded.Shuffle,
                                            contentDescription = s.player.shuffle,
                                            onClick = onShuffle,
                                            selected = state.shuffleEnabled,
                                        ),
                                    )
                                }
                                if (onRepeat != null) {
                                    add(
                                        CpDockPillAction(
                                            icon = if (state.repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                            contentDescription = when (state.repeatMode) {
                                                RepeatMode.ONE -> s.player.repeatOne
                                                RepeatMode.ALL -> s.player.repeatAll
                                                RepeatMode.OFF -> s.player.repeat
                                            },
                                            onClick = onRepeat,
                                            selected = state.repeatMode != RepeatMode.OFF,
                                        ),
                                    )
                                }
                                add(
                                    CpDockPillAction(
                                        icon = if (state.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                        contentDescription = if (state.isFavorite) s.player.unlike else s.player.like,
                                        onClick = onLike,
                                        selected = state.isFavorite,
                                    ),
                                )
                                add(
                                    CpDockPillAction(
                                        icon = Icons.Rounded.MoreHoriz,
                                        contentDescription = s.player.more,
                                        onClick = onMore,
                                    ),
                                )
                            }
                            CpExpressivePillDock(
                                actions = dockActions,
                                trayColor = colors.onSurface.copy(alpha = 0.12f),
                                activeChipColor = colors.primaryContainer,
                                activeContentColor = colors.onPrimaryContainer,
                                inactiveContentColor = colors.onSurface.copy(alpha = 0.86f),
                            )
                            val lyricsInteraction = remember { MutableInteractionSource() }
                            Surface(
                                onClick = onToggleLyrics,
                                modifier = Modifier
                                    .size(50.dp)
                                    .cpPressScale(lyricsInteraction, pressedScale = 0.90f)
                                    .testTag("player-lyrics-toggle"),
                                shape = CircleShape,
                                color = colors.onSurface.copy(alpha = 0.12f),
                                contentColor = colors.onSurface,
                                interactionSource = lyricsInteraction,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lyrics,
                                        contentDescription = s.player.lyricsExpand,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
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

/** 经典大封面主舞台：大圆角封面 + 紧贴下方的双行同步歌词预览（点击直达全屏歌词）。 */
@Composable
private fun ClassicCoverStage(
    track: TrackSummary,
    state: PlaybackUiState,
    config: MobilePlayerCustomConfig,
    positionFlow: Flow<Long>?,
    initialPositionMs: Long,
    compact: Boolean,
    onToggleLyrics: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    dismissGesture: Modifier,
    artworkModifier: Modifier,
    modifier: Modifier = Modifier,
) {
    val (swipeX, swipeMod) = rememberExpressiveArtworkSwipe(track.id, onSkipNext, onSkipPrevious)
    val maxSwipeOffsetPx = with(LocalDensity.current) { 104.dp.toPx() }
    val scale by animateFloatAsState(
        targetValue = if (state.isPlaying) 1f else 0.94f,
        animationSpec = CpMotion.spatialSlow(),
        label = "expressiveClassicArtScale",
    )
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val lyricsAllowance = if (compact) 54.dp else 72.dp
        val gap = if (compact) 10.dp else 16.dp
        val artSize = minOf(
            maxWidth,
            (maxHeight - lyricsAllowance - gap - 8.dp).coerceAtLeast(140.dp),
        )
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Surface(
                modifier = Modifier
                    .size(artSize)
                    .graphicsLayer {
                        val dx = swipeX.value
                        scaleX = scale
                        scaleY = scale
                        translationX = dx
                        rotationZ = (dx / maxSwipeOffsetPx) * 2.5f
                        alpha = 1f - (abs(dx) / maxSwipeOffsetPx) * 0.22f
                    }
                    .then(artworkModifier)
                    .then(dismissGesture)
                    .then(swipeMod)
                    .testTag("player-artwork"),
                shape = MaterialTheme.shapes.extraLarge,
                color = cpNestedSurface(),
                shadowElevation = 6.dp,
            ) {
                CpArtworkImage(
                    request = rememberCoverImageRequest(track.coverUrl, targetPx = 512, placeholderBucketPx = 128),
                    contentDescription = track.album ?: track.name,
                    contentScale = ContentScale.Crop,
                    placeholderCorner = 0.dp,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.height(gap))
            ClassicInlineLyricsLeaf(
                state = state,
                config = config,
                positionFlow = positionFlow,
                initialPositionMs = initialPositionMs,
                compact = compact,
                onClick = onToggleLyrics,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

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
    val positionMs = positionFlow?.let { flow ->
        flow.collectAsState(initial = initialPositionMs).value
    } ?: state.positionMs
    InlineLyricsPreview(
        lyricsState = state.lyrics,
        positionMs = positionMs,
        isPlaying = state.isPlaying,
        config = config,
        trackId = state.currentTrack?.id,
        compact = compact,
        onClick = onClick,
        modifier = modifier,
    )
}

/** 拆出标题括号里的版本后缀（如「如果爱忘了 (live)」→ 主标题「如果爱忘了」+ 副标「live」）。 */
private fun splitEditorialTitle(rawTitle: String): Pair<String, String?> {
    val trimmed = rawTitle.trim()
    val match = Regex("""^(.*?)\s*[（(]([^()（）]{1,24})[)）]\s*$""").matchEntire(trimmed)
    if (match != null) {
        val main = match.groupValues[1].trim()
        val tag = match.groupValues[2].trim()
        if (main.isNotEmpty() && tag.isNotEmpty()) return main to tag
    }
    return trimmed to null
}

/**
 * M3E 表现力花型海报舞台：
 * - 上区：巨幅粗体主标题；
 * - 中区：实时平滑逐字歌词条（填补中间呼吸空白，点击展开全屏歌词）；
 * - 下区：左下元数据与等宽实时时间码 + 右下 [CpPosterArtwork] 花型/星芒变形封面。
 */
@Composable
private fun EditorialPosterStage(
    track: TrackSummary,
    state: PlaybackUiState,
    config: MobilePlayerCustomConfig,
    positionFlow: Flow<Long>?,
    initialPositionMs: Long,
    compact: Boolean,
    onToggleLyrics: () -> Unit,
    onArtistClick: ((ArtistSummary) -> Unit)?,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    dismissGesture: Modifier,
    artworkModifier: Modifier,
    titleModifier: Modifier,
    artistModifier: Modifier,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val (headline, versionTag) = remember(track.name) { splitEditorialTitle(track.name) }
    val (swipeX, swipeMod) = rememberExpressiveArtworkSwipe(track.id, onSkipNext, onSkipPrevious)
    val maxSwipeOffsetPx = with(LocalDensity.current) { 104.dp.toPx() }
    val headlineFontSize = when {
        compact && headline.length > 10 -> 24.sp
        headline.length <= 6 -> 42.sp
        headline.length <= 12 -> 32.sp
        else -> 26.sp
    }
    val headlineLineHeight = (headlineFontSize.value * 1.15f).sp

    BoxWithConstraints(
        modifier = modifier.then(dismissGesture).padding(vertical = 2.dp),
    ) {
        val artSize = minOf(maxWidth * 0.54f, maxHeight * 0.46f).coerceIn(146.dp, 214.dp)

        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // 上区：巨幅编辑感主标题
            CpText(
                text = headline,
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .padding(top = if (compact) 2.dp else 6.dp)
                    .then(titleModifier)
                    .testTag("player-track-title"),
                style = MaterialTheme.typography.displaySmall.copy(
                    fontSize = headlineFontSize,
                    lineHeight = headlineLineHeight,
                    fontWeight = FontWeight.ExtraBold,
                ),
                color = colors.primary,
                maxLines = 2,
            )

            // 中区：实时逐字卡拉OK歌词（独立叶子节点，仅本区块在播放时丝滑插值扫词）
            PosterKaraokeLyricsStrip(
                state = state,
                config = config,
                positionFlow = positionFlow,
                initialPositionMs = initialPositionMs,
                compact = compact,
                onClick = onToggleLyrics,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = if (compact) 4.dp else 8.dp),
            )

            // 下区：左下元数据与时间码 + 右下有机花型变形封面
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = if (compact) 4.dp else 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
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
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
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
                    )
                }

                CpPosterArtwork(
                    isPlaying = state.isPlaying,
                    modifier = Modifier
                        .size(artSize)
                        .graphicsLayer {
                            val dx = swipeX.value
                            translationX = dx
                            rotationZ = (dx / maxSwipeOffsetPx) * 4f
                            alpha = 1f - (abs(dx) / maxSwipeOffsetPx) * 0.22f
                        }
                        .then(artworkModifier)
                        .then(swipeMod)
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

/**
 * 花型海报中区的平滑逐字卡拉OK歌词条。
 *
 * - 当存在 `SyncedWord` 逐字时间戳且正在播放时，以 `withFrameMillis` 在 200ms 引擎锚点间平滑外推，
 *   对当前音节/字符做逐字渐变扫亮，暂停即刻停帧零空转；
 * - 无逐字时间戳时平滑淡入淡出当前行 + 译文/下一句预览；
 * - 独立作为叶子组件订阅 `positionFlow`，不拖累海报其余元素重组。
 */
@Composable
private fun PosterKaraokeLyricsStrip(
    state: PlaybackUiState,
    config: MobilePlayerCustomConfig,
    positionFlow: Flow<Long>?,
    initialPositionMs: Long,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    val colors = MaterialTheme.colorScheme
    val enginePosMs = positionFlow?.let { flow ->
        flow.collectAsState(initial = initialPositionMs).value
    } ?: state.positionMs
    val trackId = state.currentTrack?.id
    val offset = trackId?.let(LyricOffsetManager::getOffset) ?: 0L
    val lines = (state.lyrics as? LyricsState.Success)?.lines.orEmpty()
    val hasWordTimings = remember(lines) { lines.any { it.words.isNotEmpty() } }

    // 播放中且有逐字时间戳时按帧平滑外推当前毫秒（上限 350ms 防止引擎卡顿时漂移）
    var livePosMs by remember(trackId) { mutableLongStateOf(enginePosMs) }
    LaunchedEffect(enginePosMs, state.isPlaying, hasWordTimings, trackId) {
        livePosMs = enginePosMs
        if (!state.isPlaying || !hasWordTimings) return@LaunchedEffect
        val anchorFrame = withFrameMillis { it }
        while (true) {
            val nowFrame = withFrameMillis { it }
            val delta = (nowFrame - anchorFrame).coerceIn(0L, 350L)
            livePosMs = enginePosMs + delta
        }
    }

    val effectivePos = (livePosMs + offset).coerceAtLeast(0L)
    val isJapaneseLyrics = remember(lines) { lines.any { it.text.containsKana() } }
    val activeIndex = remember(lines, effectivePos) {
        val exact = lines.indexOfFirst { line ->
            !line.isBackground && line.time <= effectivePos && (line.endTime?.let { effectivePos < it } ?: false)
        }
        if (exact >= 0) exact else lines.indexOfLast { !it.isBackground && it.time <= effectivePos }
    }
    val activeLine = lines.getOrNull(activeIndex)
    val fallbackLabel = when (val lyrics = state.lyrics) {
        LyricsState.Loading -> s.player.lyricsLoading
        LyricsState.NoLyrics -> s.player.lyricsEmpty
        is LyricsState.Error -> s.player.lyricsError(lyrics.message)
        else -> s.player.lyricsIdle
    }
    val primaryText = activeLine?.let { RubyText.strip(it.text) }?.takeIf(String::isNotBlank) ?: fallbackLabel
    val isLineJapanese = isJapaneseLyrics || activeLine?.text?.containsKana() == true

    val brightInk = colors.onSurface
    val dimInk = colors.onSurface.copy(alpha = 0.34f)
    val activeAnnotated = buildAnnotatedString {
        append(primaryText)
        if (activeLine != null && activeLine.words.isNotEmpty()) {
            addStyle(SpanStyle(color = dimInk), 0, length)
            var cursor = 0
            activeLine.words.forEach { word ->
                val wordText = RubyText.strip(word.text)
                if (wordText.isEmpty()) return@forEach
                val start = primaryText.indexOf(wordText, cursor)
                if (start < 0) return@forEach
                val end = start + wordText.length
                cursor = end
                when {
                    effectivePos >= word.endTime -> {
                        addStyle(SpanStyle(color = brightInk), start, end)
                    }
                    effectivePos > word.beginTime -> {
                        val wordDuration = (word.endTime - word.beginTime).coerceAtLeast(1L).toFloat()
                        val fraction = ((effectivePos - word.beginTime) / wordDuration).coerceIn(0f, 1f)
                        val charCount = wordText.length
                        if (charCount <= 1) {
                            val blended = lerpColor(dimInk, brightInk, fraction)
                            addStyle(SpanStyle(color = blended), start, end)
                        } else {
                            // 多字词块按字符区间逐字推进扫亮
                            val scaled = fraction * charCount
                            val litChars = scaled.toInt().coerceIn(0, charCount)
                            if (litChars > 0) {
                                addStyle(SpanStyle(color = brightInk), start, start + litChars)
                            }
                            if (litChars < charCount) {
                                val charFrac = (scaled - litChars).coerceIn(0f, 1f)
                                val partialColor = lerpColor(dimInk, brightInk, charFrac)
                                addStyle(SpanStyle(color = partialColor), start + litChars, start + litChars + 1)
                            }
                        }
                    }
                }
            }
        }
    }

    val translation = activeLine?.translation?.takeIf { config.showTranslation && it.isNotBlank() }
    val nextLineText = remember(lines, activeIndex) {
        lines.drop((activeIndex + 1).coerceAtLeast(0))
            .firstOrNull { !it.isBackground }
            ?.let { RubyText.strip(it.text) }
            ?.takeIf(String::isNotBlank)
            .orEmpty()
    }
    val secondaryText = translation ?: nextLineText
    val isSecondaryJapanese = translation == null && (isJapaneseLyrics || secondaryText.containsKana())
    val lyricFontSp = if (compact) 17.sp else 20.sp

    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.large)
            .clickable(role = Role.Button, onClickLabel = s.player.lyricsExpand, onClick = onClick)
            .padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        CpText(
            text = activeAnnotated,
            modifier = Modifier.fillMaxWidth().testTag("player-current-lyric"),
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = lyricFontSp,
                lineHeight = (lyricFontSp.value * 1.32f).sp,
                fontWeight = FontWeight.Bold,
            ),
            color = if (activeLine != null) brightInk else colors.onSurfaceVariant,
            maxLines = 2,
            isJapanese = isLineJapanese,
        )
        if (secondaryText.isNotBlank()) {
            CpText(
                text = secondaryText,
                modifier = Modifier.fillMaxWidth().testTag("player-secondary-lyric"),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant.copy(alpha = 0.76f),
                maxLines = 1,
                reveal = CpTextReveal.Marquee,
                isJapanese = isSecondaryJapanese,
            )
        }
    }
}

@Composable
private fun PosterTimecodeLeaf(
    state: PlaybackUiState,
    positionFlow: Flow<Long>?,
    initialPositionMs: Long,
) {
    val positionMs = positionFlow?.let { flow ->
        flow.collectAsState(initial = initialPositionMs).value
    } ?: state.positionMs
    val duration = state.durationMs.coerceAtLeast(0L)
    val totalText = if (duration > 0L) formatTimeMs(duration) else SeekAvailability.UNKNOWN_DURATION_LABEL
    CpText(
        text = "${formatTimeMs(positionMs)} / $totalText",
        style = CpTypography.timecode(MaterialTheme.typography.titleMedium),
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
