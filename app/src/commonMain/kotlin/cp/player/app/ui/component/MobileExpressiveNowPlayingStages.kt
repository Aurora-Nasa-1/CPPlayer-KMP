package cp.player.app.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import cp.player.app.ui.feedback.CpHaptic
import cp.player.app.ui.feedback.LocalCpHaptics
import cp.player.app.ui.model.MobilePlayerCustomConfig
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpTypography
import cp.player.app.ui.theme.parsePlayerTitle
import cp.player.app.ui.util.SeekAvailability
import cp.player.app.ui.util.formatTimeMs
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

/** 经典大封面主舞台：大圆角封面 + 可选内嵌曲目抬头 + 双行同步歌词预览（点击直达全屏歌词）。 */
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
                    isPlaying = state.isPlaying,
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
