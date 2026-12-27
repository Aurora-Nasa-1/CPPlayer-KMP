package cp.player.app.ui.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
            showTimeLabels = !config.posterMode,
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
 * M3E 三段式顶栏页面指示器：**紧凑胶囊内的三个点**。
 *
 * - 外层为 22dp 高的微弱吨位圆角胶囊，与顶栏按钮材质一致，紧致不散落；
 * - 未选中 = 5dp 圆点、`onSurfaceVariant` 36% 透明度；
 * - 选中 = 14dp 圆头短横、主题 primary，随横滑偏移连续插值过渡；
 * - 点间留白 5dp，整串视觉宽约 49dp，窄屏下绝对居中也不挤压两侧按钮；
 * - 每个点保持 32dp 纵向热区与完整无障碍语义标签。
 */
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
    val inactiveColor = colors.onSurfaceVariant.copy(alpha = 0.36f)
    val activeColor = colors.primary
    Box(
        modifier = modifier.testTag("three-pane-dots"),
        contentAlignment = Alignment.Center,
    ) {
        // 视觉胶囊 22dp 高（外框比 32dp 热区上下各内缩 5dp）
        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(vertical = 5.dp)
                .clip(CircleShape)
                .background(colors.onSurface.copy(alpha = 0.09f))
                .border(0.5.dp, colors.outlineVariant.copy(alpha = 0.14f), CircleShape),
        )
        Row(
            modifier = Modifier.padding(horizontal = 5.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            labels.forEachIndexed { index, label ->
                val activeFraction = (1f - abs(pagePosition - index)).coerceIn(0f, 1f)
                val dotWidth = lerpDp(5.dp, 14.dp, activeFraction)
                val dotColor = lerpColor(inactiveColor, activeColor, activeFraction)
                Box(
                    modifier = Modifier
                        .height(32.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Tab,
                            onClickLabel = s.player.switchToTab(label),
                            onClick = { onSelect(index) },
                        )
                        .padding(horizontal = 2.5.dp)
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
        targetValue = if (collapsePressed) 12.dp else 21.dp,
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
                .cpPressScale(playInteraction, pressedScale = 0.90f)
                .testTag("player-play-pause"),
            shape = cp.player.app.ui.theme.rememberCpCornerShape(playCorner.coerceAtLeast(0.dp)),
            color = colors.surfaceContainerHighest.copy(alpha = 0.88f),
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
            shape = cp.player.app.ui.theme.rememberCpCornerShape(collapseCorner.coerceAtLeast(0.dp)),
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
