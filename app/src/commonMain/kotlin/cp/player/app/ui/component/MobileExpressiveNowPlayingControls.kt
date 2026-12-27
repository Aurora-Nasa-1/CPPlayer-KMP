package cp.player.app.ui.component

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp as lerpDp
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.model.MobilePlayerCustomConfig
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.MergedPlayMode
import cp.player.app.ui.util.SeekAvailability
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.app.ui.util.resolveMergedPlayMode
import cp.player.core.music.TrackSummary
import cp.player.core.playback.PlaybackUiState
import kotlinx.coroutines.flow.Flow
import kotlin.math.abs

/**
 * 底部播控组合：进度条 + 雕塑感三键主走带 + 精简模式坞（合并播放模式 / 红心 / 更多 | 歌词）。
 */
@Composable
internal fun ExpressivePlayerBottomDock(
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
        )
        CpExpressiveTransportCluster(
            isPlaying = state.isPlaying,
            isBuffering = state.isBuffering,
            onPrevious = onSkipPrevious,
            onTogglePlay = onTogglePlay,
            onNext = onSkipNext,
            compact = metrics.compact,
            buttonHeight = metrics.transportHeight * config.controlsScale.coerceIn(0.85f, 1.15f),
            modifier = Modifier.testTag("player-play-pause"),
        )
        state.error?.takeIf(String::isNotBlank)?.let { error ->
            CpText(
                error, modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodySmall,
                color = colors.error, textAlign = TextAlign.Center,
                maxLines = if (metrics.compact) 1 else 3,
                reveal = if (metrics.compact) CpTextReveal.Marquee else CpTextReveal.None,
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

/** 每个可选页面占用独立的触控区域，指示条跟随横滑进度变化。 */
@Composable
internal fun ExpressiveThreePaneDots(
    currentPage: Int,
    supportsComments: Boolean,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    currentPageOffsetFraction: Float = 0f,
) {
    val s = cpStrings()
    val colors = MaterialTheme.colorScheme
    val labels = remember(supportsComments, s) {
        listOf(
            s.player.tabLyrics,
            s.player.tabSong,
            if (supportsComments) s.player.tabComments else s.player.tabQueue,
        )
    }
    val pagePosition = (currentPage + currentPageOffsetFraction).coerceIn(0f, labels.lastIndex.toFloat())
    Row(
        modifier = modifier
            .width(144.dp)
            .testTag("three-pane-dots")
            .selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        labels.forEachIndexed { index, label ->
            val activeFraction = (1f - abs(pagePosition - index)).coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(CircleShape)
                    .selectable(
                        selected = currentPage == index,
                        role = Role.Tab,
                        onClick = { onSelect(index) },
                    )
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .width(lerpDp(8.dp, 28.dp, activeFraction))
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(lerpColor(colors.outline, colors.primary, activeFraction)),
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
internal fun ExpressiveThreePaneTrackBanner(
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

/** 全屏歌词底部的极简播控条：左侧圆钮播放/暂停 + 中间纤细可拖进度条 + 右侧收起歌词按钮。 */
@Composable
internal fun LyricsMinimalControlBar(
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
    val playPressed by playInteraction.collectIsPressedAsState()
    val collapsePressed by collapseInteraction.collectIsPressedAsState()
    val playCorner by animateDpAsState(
        targetValue = when {
            playPressed -> 12.dp
            state.isPlaying -> 15.dp
            else -> 24.dp
        },
        animationSpec = CpMotion.spatialFast(),
        label = "lyricsMinimalPlayCorner",
    )
    val collapseCorner by animateDpAsState(
        targetValue = if (collapsePressed) 12.dp else 24.dp,
        animationSpec = CpMotion.spatialFast(),
        label = "lyricsMinimalCollapseCorner",
    )
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            onClick = onTogglePlay,
            modifier = Modifier
                .size(48.dp)
                .semantics { contentDescription = s.player.playOrPause(state.isPlaying) }
                .cpPressScale(playInteraction, pressedScale = 0.90f)
                .testTag("player-play-pause"),
            shape = cp.player.app.ui.theme.rememberCpCornerShape(playCorner.coerceAtLeast(0.dp)),
            color = colors.primary,
            contentColor = colors.onPrimary,
            interactionSource = playInteraction,
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (state.isBuffering) {
                    CpLoadingIndicator(Modifier.size(22.dp), color = colors.onPrimary)
                } else {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null,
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
                .size(48.dp)
                .cpPressScale(collapseInteraction, pressedScale = 0.90f)
                .testTag("player-lyrics-toggle"),
            shape = cp.player.app.ui.theme.rememberCpCornerShape(collapseCorner.coerceAtLeast(0.dp)),
            color = colors.primaryContainer,
            contentColor = colors.onPrimaryContainer,
            interactionSource = collapseInteraction,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Lyrics,
                    contentDescription = s.player.lyricsCollapse,
                    modifier = Modifier.size(24.dp),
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
