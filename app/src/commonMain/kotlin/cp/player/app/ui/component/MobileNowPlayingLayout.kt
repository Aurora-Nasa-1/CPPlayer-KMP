package cp.player.app.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AccessAlarm
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import cp.player.app.ui.theme.cpNestedSurface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.ui.model.MobilePlayerCustomConfig
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpTypography
import cp.player.app.ui.util.SeekAvailability
import cp.player.app.ui.util.formatTimeMs
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.ArtistSummary
import cp.player.core.music.TrackSummary
import cp.player.core.playback.PlaybackUiState
import cp.player.core.playback.RepeatMode
import kotlinx.coroutines.flow.Flow
import kotlin.math.abs

/** 极简播放器。封面和歌词共享底栏，先测量标题与控件，再把剩余高度交给封面。 */
@Composable
internal fun MobileNowPlayingLayout(
    state: PlaybackUiState,
    positionFlow: Flow<Long>? = null,
    initialPositionMs: Long = state.positionMs,
    config: MobilePlayerCustomConfig,
    lyricsExpanded: Boolean,
    supportsComments: Boolean,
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
    onComments: () -> Unit,
    onMore: () -> Unit,
    onCast: () -> Unit,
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
    val immersiveInteractionModifier = rememberPlayerImmersiveIdleModifier(
        lyricsExpanded = lyricsExpanded,
        isImmersive = isImmersive,
        config = config,
        onImmersiveChange = onImmersiveChange,
    )

    BoxWithConstraints(
        modifier,
        contentAlignment = Alignment.TopCenter,
    ) {
        val compact = maxHeight < 700.dp || LocalDensity.current.fontScale > 1.25f
        // 窄屏收一点边距，避免 360dp 机型上封面被挤得太小；大屏仍用统一留白。
        val horizontalPadding = when {
            maxWidth < 340.dp -> 12.dp
            maxWidth < 380.dp -> 20.dp
            maxWidth < 440.dp -> 24.dp
            else -> CpSpacing.playerHorizontal
        }
        Column(
            contentModifier.widthIn(max = CpSpacing.playerMaxWidth).fillMaxSize()
                .padding(horizontal = horizontalPadding)
                .then(immersiveInteractionModifier),
        ) {
            AnimatedVisibility(
                visible = !isImmersive,
                enter = CpMotion.immersiveBarEnter(fromTop = true),
                exit = CpMotion.immersiveBarExit(fromTop = true),
            ) {
                Box(
                    Modifier.fillMaxWidth().height(CpSpacing.touchTarget)
                        .then(dismissGesture),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(CpSpacing.touchTarget)
                            .clickable(
                                role = Role.Button,
                                onClickLabel = s.player.collapse,
                                onClick = onBack,
                            )
                            .semantics { contentDescription = s.player.collapse }
                            .testTag("player-collapse"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.width(36.dp).height(4.dp).clip(CircleShape)
                                .background(colors.onSurface.copy(alpha = 0.42f)),
                        )
                    }
                }
            }
            val track = state.currentTrack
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
            AnimatedContent(
                targetState = lyricsExpanded,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                transitionSpec = { CpMotion.lyricsFocus(expanding = targetState) },
                label = "mobile-player-focus",
            ) { expanded ->
                if (expanded) {
                    Column(Modifier.fillMaxSize()) {
                        AnimatedVisibility(
                            visible = !isImmersive,
                            enter = CpMotion.immersiveBarEnter(fromTop = true),
                            exit = CpMotion.immersiveBarExit(fromTop = true),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                PlayerArtwork(
                                    track, state.isPlaying,
                                    Modifier.size(52.dp).then(if (lyricsExpanded) artworkModifier else Modifier)
                                        // 涟漪跟随封面的 12dp 圆角；外层 clickable 不先 clip 会露出方角。
                                        .clip(MaterialTheme.shapes.medium)
                                        .clickable(
                                            role = Role.Button, onClickLabel = s.player.lyricsCollapse,
                                            onClick = onToggleLyrics,
                                        ),
                                )
                                Spacer(Modifier.width(12.dp))
                                TrackHeading(
                                    track = track,
                                    large = false,
                                    onArtistClick = onArtistClick,
                                    modifier = Modifier.weight(1f),
                                    titleModifier = if (lyricsExpanded) titleModifier else Modifier,
                                    artistModifier = if (lyricsExpanded) artistModifier else Modifier,
                                    marqueeEnabled = state.isPlaying && !isTransitionRunning,
                                )
                                if (isAndroidPlatform()) {
                                    PlayerIconButton(
                                        if (isImmersive) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                        if (isImmersive) s.player.exitImmersive else s.player.immersive,
                                        onToggleImmersive,
                                        selected = isImmersive,
                                    )
                                }
                                PlayerIconButton(
                                    Icons.Rounded.Translate, s.player.translation, onToggleTranslation,
                                    selected = config.showTranslation,
                                )
                            }
                        }
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            lyricsContent(Modifier.fillMaxSize().testTag("player-full-lyrics"))
                        }
                    }
                } else {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val artworkGap = if (compact) 8.dp else 16.dp
                        val bottomGap = if (compact) 0.dp else 8.dp
                        val (artworkSwipeX, artworkSwipeModifier) = rememberPlayerArtworkSwipe(
                            trackId = track.id,
                            onSkipNext = onSkipNext,
                            onSkipPrevious = onSkipPrevious,
                        )
                        val maxSwipeOffsetPx = with(LocalDensity.current) { 104.dp.toPx() }
                        val showAlbum = maxHeight / LocalDensity.current.fontScale.coerceAtLeast(1f) >= 160.dp
                        Column(Modifier.fillMaxSize()) {
                            BoxWithConstraints(
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                // 长屏把额外留白按 4:6 分配在封面上下，短屏仍可铺满正方形。
                                contentAlignment = BiasAlignment(horizontalBias = 0f, verticalBias = -0.2f),
                            ) {
                                // 经典视图中封面与标题栏对齐。先测文字和控件，再取剩余区域可容纳的最大正方形。
                                val artSize = minOf(maxWidth, maxHeight)
                                PlayerArtwork(
                                    track, state.isPlaying,
                                    Modifier.size(artSize)
                                        .graphicsLayer {
                                            val dx = artworkSwipeX.value
                                            translationX = dx
                                            rotationZ = (dx / maxSwipeOffsetPx) * 2.5f
                                            alpha = 1f - (abs(dx) / maxSwipeOffsetPx) * 0.22f
                                        }
                                        .then(if (lyricsExpanded) Modifier else artworkModifier)
                                        .then(dismissGesture)
                                        .then(artworkSwipeModifier)
                                        .testTag("player-artwork"),
                                    targetSize = artSize,
                                    corner = config.coverCornerDp.coerceIn(8, 40).dp,
                                    elevation = config.coverElevationDp.coerceIn(0, 32).dp,
                                )
                            }
                            Spacer(Modifier.height(artworkGap))
                            Column(
                                Modifier.fillMaxWidth().padding(bottom = if (compact) 0.dp else 8.dp),
                            ) {
                                if (showAlbum) {
                                    AlbumEyebrow(
                                        album = track.album,
                                        fallback = s.player.nowPlaying,
                                        modifier = Modifier.testTag("player-album"),
                                    )
                                    Spacer(Modifier.height(if (compact) 4.dp else 6.dp))
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TrackHeading(
                                        track = track,
                                        large = !compact,
                                        onArtistClick = onArtistClick,
                                        modifier = Modifier.weight(1f),
                                        titleModifier = if (lyricsExpanded) Modifier else titleModifier,
                                        artistModifier = if (lyricsExpanded) Modifier else artistModifier,
                                        marqueeEnabled = state.isPlaying && !isTransitionRunning,
                                    )
                                    PlayerIconButton(
                                        if (state.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                        if (state.isFavorite) s.player.unlike else s.player.like,
                                        onLike, selected = state.isFavorite,
                                        iconSize = CpSpacing.playerFavoriteIcon,
                                        showSelectionContainer = false,
                                        modifier = Modifier.testTag("player-favorite"),
                                    )
                                    PlayerIconButton(
                                        Icons.Rounded.MoreHoriz, s.player.more, onMore,
                                        iconSize = 22.dp,
                                        modifier = Modifier.testTag("player-more"),
                                    )
                                }
                            }
                            Spacer(Modifier.height(bottomGap))
                        }
                    }
                }
            }
            AnimatedVisibility(
                visible = !isImmersive,
                enter = CpMotion.immersiveBarEnter(fromTop = false),
                exit = CpMotion.immersiveBarExit(fromTop = false),
            ) {
                // 两种焦点共用同一份时间轴和按键，切换时只改变间距，避免双重进度条和焦点丢失。
                val controlsGap by animateDpAsState(
                    targetValue = if (lyricsExpanded || compact) 0.dp else 12.dp,
                    animationSpec = CpMotion.spatial(),
                    label = "playerControlGap",
                )
                val bottomInset by animateDpAsState(
                    targetValue = if (lyricsExpanded || compact) 8.dp else 20.dp,
                    animationSpec = CpMotion.spatial(),
                    label = "playerControlInset",
                )
                Column(Modifier.fillMaxWidth().testTag("player-transport")) {
                    PlayerTimeline(state, positionFlow, initialPositionMs, onSeek)
                    Spacer(Modifier.height(controlsGap.coerceAtLeast(0.dp)))
                    Row(
                        Modifier.fillMaxWidth().height(if (compact) 64.dp else 84.dp),
                        horizontalArrangement = if (onShuffle != null || onRepeat != null) {
                            Arrangement.SpaceBetween
                        } else {
                            Arrangement.SpaceEvenly
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (onShuffle != null) {
                            PlayerIconButton(
                                icon = Icons.Rounded.Shuffle,
                                label = s.player.shuffle,
                                onClick = onShuffle,
                                selected = state.shuffleEnabled,
                                iconSize = 20.dp,
                                modifier = Modifier.testTag("player-shuffle"),
                            )
                        }
                        PlayerIconButton(
                            Icons.Rounded.SkipPrevious, s.player.previousTrack, onSkipPrevious, iconSize = 34.dp,
                        )
                        Box(contentAlignment = Alignment.Center) {
                            PlayerIconButton(
                                if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                s.player.playOrPause(state.isPlaying),
                                onTogglePlay, iconSize = 48.dp,
                                modifier = Modifier.size(if (compact) 64.dp else 72.dp).testTag("player-play-pause"),
                            )
                            if (state.isBuffering) {
                                CpLoadingIndicator(Modifier.align(Alignment.BottomCenter).size(12.dp))
                            }
                        }
                        PlayerIconButton(
                            Icons.Rounded.SkipNext, s.player.nextTrack, onSkipNext, iconSize = 34.dp,
                        )
                        if (onRepeat != null) {
                            PlayerIconButton(
                                icon = if (state.repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                label = when (state.repeatMode) {
                                    RepeatMode.ONE -> s.player.repeatOne
                                    RepeatMode.ALL -> s.player.repeatAll
                                    RepeatMode.OFF -> s.player.repeat
                                },
                                onClick = onRepeat,
                                selected = state.repeatMode != RepeatMode.OFF,
                                iconSize = 20.dp,
                                modifier = Modifier.testTag("player-repeat"),
                            )
                        }
                    }
                    state.error?.takeIf(String::isNotBlank)?.let { error ->
                        CpText(
                            error, modifier = Modifier.fillMaxWidth(),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.error, textAlign = TextAlign.Center,
                            maxLines = if (compact) 1 else 3,
                            reveal = if (compact) CpTextReveal.Marquee else CpTextReveal.None,
                        )
                    }
                    Spacer(Modifier.height(controlsGap.coerceAtLeast(0.dp)))
                    Row(
                        Modifier.fillMaxWidth().height(if (compact) CpSpacing.touchTarget else 64.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PlayerIconButton(
                            Icons.Rounded.Lyrics,
                            if (lyricsExpanded) s.player.lyricsCollapse else s.player.lyricsExpand,
                            onToggleLyrics, selected = lyricsExpanded,
                            modifier = Modifier.testTag("player-lyrics-toggle"),
                        )
                        if (supportsComments) {
                            PlayerIconButton(
                                Icons.AutoMirrored.Rounded.Comment, s.player.songComments, onComments,
                                modifier = Modifier.testTag("player-comments"),
                            )
                        } else {
                            Spacer(Modifier.size(CpSpacing.touchTarget))
                        }
                        PlayerIconButton(
                            Icons.Rounded.Cast, s.player.audioOutputDevice, onCast,
                            modifier = Modifier.testTag("player-cast"),
                        )
                        PlayerIconButton(
                            Icons.AutoMirrored.Rounded.QueueMusic, s.player.queue, onQueue,
                            modifier = Modifier.testTag("player-queue"),
                        )
                    }
                    Spacer(Modifier.height(bottomInset.coerceAtLeast(0.dp)))
                }
            }
        }
    }
}

@Composable
internal fun AlbumEyebrow(
    album: String?,
    fallback: String,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val label = album?.takeIf(String::isNotBlank) ?: fallback
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(20.dp).clip(CircleShape)
                .background(colors.onSurface.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.MusicNote, null, Modifier.size(12.dp),
                tint = colors.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(7.dp))
        CpText(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            reveal = CpTextReveal.Marquee,
        )
    }
}

@Composable
internal fun TrackHeading(
    track: TrackSummary,
    large: Boolean,
    onArtistClick: ((ArtistSummary) -> Unit)?,
    modifier: Modifier = Modifier,
    titleModifier: Modifier = Modifier,
    artistModifier: Modifier = Modifier,
    marqueeEnabled: Boolean = true,
) {
    Column(modifier) {
        CpText(
            track.name,
            modifier = Modifier.then(titleModifier).testTag("player-track-title"),
            style = if (large) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1, reveal = CpTextReveal.Marquee,
            marqueeEnabled = marqueeEnabled,
        )
        Spacer(Modifier.height(4.dp))
        TrackArtistText(
            track = track, onArtistClick = onArtistClick,
            modifier = Modifier.then(artistModifier).testTag("player-track-artist"),
            style = if (large) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
            reveal = CpTextReveal.Marquee,
            marqueeEnabled = marqueeEnabled,
        )
    }
}

@Composable
private fun PlayerArtwork(
    track: TrackSummary,
    isPlaying: Boolean,
    modifier: Modifier,
    targetSize: Dp = 52.dp,
    corner: Dp = 12.dp,
    elevation: Dp = 4.dp,
) {
    val scale by animateFloatAsState(
        if (isPlaying) 1f else 0.94f,
        animationSpec = CpMotion.spatialSlow(), label = "mobile-artwork-scale",
    )
    Surface(
        modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
        shape = cp.player.app.ui.theme.rememberCpCornerShape(corner),
        color = cpNestedSurface(),
        shadowElevation = elevation,
    ) {
        // The parent Surface owns the shape; do not introduce a second corner scale.
        CpArtworkImage(
            request = rememberCoverImageRequest(
                track.coverUrl,
                targetSizeDp = targetSize,
                placeholderBucketPx = 128,
            ),
            contentDescription = track.album ?: track.name,
            contentScale = ContentScale.Crop,
            placeholderCorner = 0.dp,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
internal fun PlayerTimeline(
    state: PlaybackUiState,
    positionFlow: Flow<Long>? = null,
    initialPositionMs: Long = state.positionMs,
    onSeek: (Long) -> Unit,
    expressiveStyle: Boolean = false,
    useWavy: Boolean = false,
    showTimeLabels: Boolean = true,
) {
    val positionMs = positionFlow?.let { flow ->
        flow.collectAsState(initial = initialPositionMs).value
    } ?: state.positionMs
    val duration = state.durationMs.coerceAtLeast(0L)
    val scrub = remember(state.currentTrack?.id) { mutableStateOf<Long?>(null) }
    val seekable = SeekAvailability.isSeekable(duration, state.isLocalizing)
    Column(Modifier.fillMaxWidth()) {
        when {
            expressiveStyle && useWavy -> {
                CpWaveSeekBar(
                    positionMs = positionMs,
                    durationMs = duration,
                    isPlaying = state.isPlaying,
                    enabled = seekable,
                    onSeek = onSeek,
                    trackKey = state.currentTrack?.id,
                    onScrubPreview = remember(scrub) { { ms: Long? -> scrub.value = ms } },
                    modifier = Modifier.fillMaxWidth().heightIn(min = CpSpacing.touchTarget).testTag("player-seek"),
                )
            }
            expressiveStyle -> {
                CpExpressiveSlider(
                    positionMs = positionMs,
                    durationMs = duration,
                    onSeek = onSeek,
                    enabled = seekable,
                    trackKey = state.currentTrack?.id,
                    onScrubPreview = remember(scrub) { { ms: Long? -> scrub.value = ms } },
                    modifier = Modifier.fillMaxWidth().heightIn(min = CpSpacing.touchTarget).testTag("player-seek"),
                )
            }
            else -> {
                CpMinimalSeekBar(
                    positionMs = positionMs, durationMs = duration, onSeek = onSeek,
                    enabled = seekable,
                    trackKey = state.currentTrack?.id,
                    onScrubPreview = remember(scrub) { { ms: Long? -> scrub.value = ms } },
                    modifier = Modifier.fillMaxWidth().testTag("player-seek"),
                )
            }
        }
        if (showTimeLabels) {
            TimelineLabels(
                state = state,
                positionMs = positionMs,
                durationMs = duration,
                scrub = scrub,
                showTotalDuration = expressiveStyle,
            )
        }
        SeekAvailability.disabledReason(duration, state.isLocalizing)?.let { reason ->
            CpText(
                reason, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/** 时间行：左「已播」/ 中「音质或睡眠定时」/ 右「总时长或剩余」。拖动时两端跟着 [scrub]。 */
@Composable
private fun TimelineLabels(
    state: PlaybackUiState,
    positionMs: Long,
    durationMs: Long,
    scrub: MutableState<Long?>,
    showTotalDuration: Boolean = false,
) {
    val s = cpStrings()
    val duration = durationMs
    val shownPositionMs = scrub.value ?: positionMs
    Row(
        Modifier.fillMaxWidth().heightIn(min = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        CpText(
            formatTimeMs(shownPositionMs),
            style = CpTypography.timecode(MaterialTheme.typography.labelMedium),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val remaining = state.sleepTimerRemainingMs ?: 0L
        if (remaining > 0L || state.sleepAfterTrack) {
            Row(
                Modifier.weight(1f).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    Icons.Rounded.AccessAlarm, null, Modifier.size(12.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(4.dp))
                CpText(
                    if (remaining > 0L) s.player.sleepRemainingLabel(formatTimeMs(remaining))
                    else s.player.sleepEndsWithTrack,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall, maxLines = 1,
                    reveal = CpTextReveal.Marquee, textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            val label = remember(state.sourceQualityLabel, state.formatInfo) { state.playerQualityLabel() }
            if (label != null) {
                BoxWithConstraints(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    // 音质行不滚动，避免产生只有分隔符与后半段数字的中间帧。
                    val available = maxWidth / LocalDensity.current.fontScale.coerceAtLeast(1f)
                    val format = state.formatInfo
                    val sampleRate = format?.sampleRate
                    val visibleLabel = when {
                        available >= 116.dp || format == null -> label
                        available >= 76.dp && format.bitDepth != null && sampleRate != null ->
                            "${format.bitDepth}bit · ${sampleRate / 1000}kHz"
                        sampleRate != null -> "${sampleRate / 1000}kHz"
                        else -> label
                    }
                    CpAutoSizeText(
                        visibleLabel, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                        minFontSize = 10.sp, modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center, reveal = CpTextReveal.Hover,
                    )
                }
            }
        }
        CpText(
            when {
                duration <= 0L -> SeekAvailability.UNKNOWN_DURATION_LABEL
                showTotalDuration -> formatTimeMs(duration)
                else -> "-${formatTimeMs((duration - shownPositionMs).coerceAtLeast(0L))}"
            },
            style = CpTypography.timecode(MaterialTheme.typography.labelMedium),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PlayerIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean? = null,
    iconSize: Dp = 23.dp,
    showSelectionContainer: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val isActiveContainer = selected == true && showSelectionContainer
    val corner by animateDpAsState(
        targetValue = when {
            pressed -> 12.dp
            isActiveContainer -> 14.dp
            else -> CpSpacing.touchTarget / 2
        },
        animationSpec = CpMotion.spatialFast(),
        label = "playerIconCorner",
    )
    val containerColor by animateColorAsState(
        targetValue = if (isActiveContainer) colors.primaryContainer else Color.Transparent,
        animationSpec = CpMotion.effectsFast(),
        label = "playerIconContainer",
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            selected != true -> colors.onSurface
            showSelectionContainer -> colors.onPrimaryContainer
            else -> colors.primary
        },
        animationSpec = CpMotion.effectsFast(),
        label = "playerIconContent",
    )
    Surface(
        onClick = onClick,
        modifier = modifier
            .size(CpSpacing.touchTarget)
            .cpPressScale(interactionSource, pressedScale = 0.88f)
            .semantics {
                if (selected != null) this.selected = selected
            },
        shape = cp.player.app.ui.theme.rememberCpCornerShape(corner.coerceAtLeast(0.dp)),
        color = containerColor,
        contentColor = contentColor,
        interactionSource = interactionSource,
    ) {
        Box(contentAlignment = Alignment.Center) {
            // 图标切换（如沉浸进/出、收藏实心/描边）走交叉淡入+微缩放，避免瞬换闪一下。
            // 动效规格必须在组合期先取值：transitionSpec lambda 不是 @Composable 作用域。
            val iconEnterFade = CpMotion.effectsFast<Float>()
            val iconExitFade = CpMotion.effectsFast<Float>()
            val iconEnterScale = CpMotion.spatialFast<Float>()
            val iconExitScale = CpMotion.spatialFast<Float>()
            AnimatedContent(
                targetState = icon,
                transitionSpec = {
                    (fadeIn(iconEnterFade) + scaleIn(iconEnterScale, initialScale = 0.82f)) togetherWith
                        (fadeOut(iconExitFade) + scaleOut(iconExitScale, targetScale = 0.82f))
                },
                label = "playerIconMorph",
            ) { currentIcon ->
                Icon(currentIcon, label, Modifier.size(iconSize))
            }
        }
    }
}
