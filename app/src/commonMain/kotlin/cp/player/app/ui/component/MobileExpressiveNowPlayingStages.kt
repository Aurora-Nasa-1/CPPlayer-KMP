package cp.player.app.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import cp.player.app.ui.feedback.CpHaptic
import cp.player.app.ui.feedback.LocalCpHaptics
import cp.player.app.ui.model.MobilePlayerCustomConfig
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.ArtistSummary
import cp.player.core.music.TrackSummary
import cp.player.core.playback.PlaybackUiState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlin.math.abs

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

/** 经典大封面主舞台：大圆角封面 + 内嵌曲目抬头 + 双行同步歌词预览（点击直达全屏歌词）。 */
@Composable
internal fun ClassicCoverStage(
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
    BoxWithConstraints(modifier.padding(vertical = lerp(4.dp, 16.dp, metrics.heightFraction))) {
        val effectiveCompact = metrics.compact || maxHeight < 290.dp
        val showPreview = maxHeight >= 64.dp + 84.dp * LocalDensity.current.fontScale
        val gap = lerp(8.dp, 18.dp, metrics.heightFraction)
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            BoxWithConstraints(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                val artSize = minOf(maxWidth, metrics.safeWidth * config.coverScale.coerceIn(0.55f, 0.95f), maxHeight, 384.dp)
                CpBufferingArtwork(
                    buffering = state.isBuffering,
                    shape = cp.player.app.ui.theme.rememberCpCornerShape(config.coverCornerDp.coerceIn(8, 40).dp),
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
                        request = rememberCoverImageRequest(track.coverUrl, targetSizeDp = artSize, placeholderBucketPx = 128),
                        contentDescription = track.album ?: track.name,
                        contentScale = ContentScale.Crop,
                        placeholderCorner = 0.dp,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Spacer(Modifier.height(gap))
            TrackHeading(
                track = track,
                large = !effectiveCompact,
                onArtistClick = onArtistClick,
                modifier = Modifier.fillMaxWidth(),
                titleModifier = titleModifier,
                artistModifier = artistModifier,
                marqueeEnabled = marqueeEnabled,
            )
            if (showPreview) {
                Spacer(Modifier.height(6.dp))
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
internal fun EditorialPosterStage(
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
    val (swipeX, rawSwipeMod) = rememberExpressiveArtworkSwipe(track.id, onSkipNext, onSkipPrevious)
    val maxSwipeOffsetPx = with(LocalDensity.current) { 104.dp.toPx() }
    BoxWithConstraints(modifier.then(dismissGesture)) {
        val compact = metrics.compact || maxHeight < 340.dp
        val gap = if (compact) 4.dp else 12.dp
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            ExpressivePlayerPoster(
                track = track,
                state = state,
                config = config,
                modifier = Modifier.fillMaxWidth().weight(1f),
                artworkModifier = Modifier
                    .graphicsLayer {
                        val dx = if (swipeToSkipEnabled) swipeX.value else 0f
                        translationX = dx
                        rotationZ = (dx / maxSwipeOffsetPx) * 4f
                        alpha = 1f - (abs(dx) / maxSwipeOffsetPx) * 0.22f
                    }
                    .then(artworkModifier)
                    .then(if (swipeToSkipEnabled) rawSwipeMod else Modifier),
                titleModifier = titleModifier,
                artistModifier = artistModifier,
                onArtistClick = onArtistClick,
                onToggleStyle = onTogglePosterMode,
            )
            ExpressiveKaraokeLine(
                state = state,
                positionFlow = positionFlow,
                initialPositionMs = initialPositionMs,
                showTranslation = config.showTranslation,
                fontSize = config.lyricsFontSizeSp.coerceIn(14, 22).sp,
                maxLines = if (compact) 1 else 2,
                compact = compact,
                onClick = onToggleLyrics,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
