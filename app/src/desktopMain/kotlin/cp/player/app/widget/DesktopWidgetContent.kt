package cp.player.app.widget

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.desktopPlatform
import cp.player.app.ui.component.CpArtworkImage
import cp.player.app.ui.component.CpConnectedIconAction
import cp.player.app.ui.component.CpExpressiveConnectedIconCluster
import cp.player.app.ui.component.CpExpressiveTransportCluster
import cp.player.app.ui.component.CpLoadingIndicator
import cp.player.app.ui.component.CpPlayPauseButton
import cp.player.app.ui.component.CpPlayingEqualizer
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpWavyProgress
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.containsKana
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.LyricOffsetManager
import cp.player.app.ui.util.formatTimeMs
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.playback.LyricsState
import cp.player.core.playback.PlaybackUiState
import cp.player.core.playback.RepeatMode
import dev.nucleusframework.window.tao.LocalTaoWindow
import dev.nucleusframework.window.windowDragArea

/**
 * 桌面 M3 Expressive 小组件内容（支持 4×1 紧凑条 / 4×2 播控卡 / 2×2 封面方格）。
 */
@Composable
internal fun DesktopWidgetContent(
    preset: WidgetSizePreset,
    alwaysOnTop: Boolean,
    onCyclePreset: () -> Unit,
    onTogglePin: () -> Unit,
    onOpenMainWindow: () -> Unit,
    onClose: () -> Unit,
) {
    val taoWindow = checkNotNull(LocalTaoWindow.current) {
        "Desktop widget requires a Tao window"
    }
    val s = cpStrings()
    val isDark = LocalIsDarkTheme.current
    val isMacOs = desktopPlatform() == "macos"
    val playback by AppModel.playback.state.collectAsState()
    val isFavorite by AppModel.currentFavoriteFlow.collectAsState()
    val track = playback.currentTrack
    val trackId = track?.id.orEmpty()
    val lyricOffset = if (trackId.isNotBlank()) LyricOffsetManager.getOffset(trackId) else 0L
    val effectivePos = playback.positionMs + lyricOffset

    val lyricLines = (playback.lyrics as? LyricsState.Success)?.lines.orEmpty()
    val isJapaneseLyrics = remember(lyricLines) { lyricLines.any { it.text.containsKana() } }
    val currentLyric = remember(playback.lyrics, effectivePos) {
        val success = playback.lyrics as? LyricsState.Success
        if (success != null && success.lines.isNotEmpty()) {
            val line = success.lines.lastOrNull { effectivePos >= it.time } ?: success.lines.first()
            line.text.trim().ifEmpty { line.translation?.trim().orEmpty() }
        } else {
            ""
        }
    }

    val coverCorner by animateDpAsState(
        targetValue = if (playback.isPlaying) 18.dp else 10.dp,
        animationSpec = CpMotion.spatial(),
        label = "desktopWidgetCoverCorner",
    )

    val surfaceShape = remember(isMacOs) {
        if (isMacOs) RoundedCornerShape(16.dp) else RectangleShape
    }

    val presetTransitionFade = CpMotion.effectsFast<Float>()
    Surface(
        modifier = Modifier.fillMaxSize(),
        shape = surfaceShape,
        color = cpCardSurface(),
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDark) 0.18f else 0.30f),
        ),
    ) {
        AnimatedContent(
            targetState = preset,
            transitionSpec = {
                fadeIn(presetTransitionFade) togetherWith fadeOut(presetTransitionFade)
            },
            label = "desktopWidgetPresetSwitch",
        ) { activePreset ->
            when (activePreset) {
                WidgetSizePreset.COMPACT_BAR -> CompactBarWidgetLayout(
                    s = s,
                    playback = playback,
                    currentLyric = currentLyric,
                    isJapaneseLyrics = isJapaneseLyrics,
                    coverCorner = coverCorner,
                    alwaysOnTop = alwaysOnTop,
                    onCyclePreset = onCyclePreset,
                    onTogglePin = onTogglePin,
                    onOpenMainWindow = onOpenMainWindow,
                    onClose = onClose,
                    dragModifier = Modifier.windowDragArea(taoWindow),
                )
                WidgetSizePreset.CONTROL_CARD -> ControlCardWidgetLayout(
                    s = s,
                    playback = playback,
                    isFavorite = isFavorite,
                    currentLyric = currentLyric,
                    isJapaneseLyrics = isJapaneseLyrics,
                    coverCorner = coverCorner,
                    alwaysOnTop = alwaysOnTop,
                    onCyclePreset = onCyclePreset,
                    onTogglePin = onTogglePin,
                    onOpenMainWindow = onOpenMainWindow,
                    onClose = onClose,
                    dragModifier = Modifier.windowDragArea(taoWindow),
                )
                WidgetSizePreset.SQUARE_TILE -> SquareTileWidgetLayout(
                    s = s,
                    playback = playback,
                    currentLyric = currentLyric,
                    isJapaneseLyrics = isJapaneseLyrics,
                    coverCorner = coverCorner,
                    alwaysOnTop = alwaysOnTop,
                    onCyclePreset = onCyclePreset,
                    onTogglePin = onTogglePin,
                    onOpenMainWindow = onOpenMainWindow,
                    onClose = onClose,
                    dragModifier = Modifier.windowDragArea(taoWindow),
                )
            }
        }
    }
}

@Composable
private fun CompactBarWidgetLayout(
    s: CpStrings,
    playback: PlaybackUiState,
    currentLyric: String,
    isJapaneseLyrics: Boolean,
    coverCorner: Dp,
    alwaysOnTop: Boolean,
    onCyclePreset: () -> Unit,
    onTogglePin: () -> Unit,
    onOpenMainWindow: () -> Unit,
    onClose: () -> Unit,
    dragModifier: Modifier,
) {
    val track = playback.currentTrack
    val progress = if (playback.durationMs > 0L) {
        (playback.positionMs.toFloat() / playback.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.weight(1f).height(22.dp).then(dragModifier)) {
                WidgetDragCaption(
                    label = s.appearance.desktopWidgetTitle,
                    modifier = Modifier.align(Alignment.CenterStart),
                )
            }
            WidgetWindowToolbar(
                s = s,
                alwaysOnTop = alwaysOnTop,
                onCyclePreset = onCyclePreset,
                onTogglePin = onTogglePin,
                onOpenMainWindow = onOpenMainWindow,
                onClose = onClose,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            WidgetArtworkThumb(
                coverUrl = track?.coverUrl,
                size = 48.dp,
                corner = coverCorner,
                isPlaying = playback.isPlaying,
                onClick = onOpenMainWindow,
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center,
            ) {
                CpText(
                    text = track?.name ?: s.messageNotify.trayNothingPlaying,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    emphasized = true,
                    marqueeEnabled = playback.isPlaying,
                )
                CpText(
                    text = currentLyric.ifBlank { track?.artist ?: "CPPlayer" },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (currentLyric.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    emphasized = true,
                    isJapanese = currentLyric.isNotBlank() && isJapaneseLyrics,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                WidgetTonalIconButton(
                    icon = Icons.Rounded.SkipPrevious,
                    contentDescription = s.player.previousTrack,
                    size = 34.dp,
                    iconSize = 18.dp,
                    onClick = { WidgetActionDispatcher.dispatch(WidgetAction.SKIP_PREVIOUS) },
                )
                CpPlayPauseButton(
                    isPlaying = playback.isPlaying,
                    onClick = { WidgetActionDispatcher.dispatch(WidgetAction.TOGGLE_PLAY_PAUSE) },
                    size = 40.dp,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    isLoading = playback.isBuffering,
                )
                WidgetTonalIconButton(
                    icon = Icons.Rounded.SkipNext,
                    contentDescription = s.player.nextTrack,
                    size = 34.dp,
                    iconSize = 18.dp,
                    onClick = { WidgetActionDispatcher.dispatch(WidgetAction.SKIP_NEXT) },
                )
            }
        }

        CpWavyProgress(
            progress = progress,
            modifier = Modifier.fillMaxWidth().height(12.dp),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
            waveFlowing = playback.isPlaying,
        )
    }
}

@Composable
private fun ControlCardWidgetLayout(
    s: CpStrings,
    playback: PlaybackUiState,
    isFavorite: Boolean,
    currentLyric: String,
    isJapaneseLyrics: Boolean,
    coverCorner: Dp,
    alwaysOnTop: Boolean,
    onCyclePreset: () -> Unit,
    onTogglePin: () -> Unit,
    onOpenMainWindow: () -> Unit,
    onClose: () -> Unit,
    dragModifier: Modifier,
) {
    val track = playback.currentTrack
    val progress = if (playback.durationMs > 0L) {
        (playback.positionMs.toFloat() / playback.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.weight(1f).height(22.dp).then(dragModifier)) {
                WidgetDragCaption(
                    label = s.appearance.desktopWidgetTitle,
                    modifier = Modifier.align(Alignment.CenterStart),
                )
            }
            WidgetWindowToolbar(
                s = s,
                alwaysOnTop = alwaysOnTop,
                onCyclePreset = onCyclePreset,
                onTogglePin = onTogglePin,
                onOpenMainWindow = onOpenMainWindow,
                onClose = onClose,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            WidgetArtworkThumb(
                coverUrl = track?.coverUrl,
                size = 64.dp,
                corner = coverCorner,
                isPlaying = playback.isPlaying,
                onClick = onOpenMainWindow,
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                CpText(
                    text = track?.name ?: s.messageNotify.trayNothingPlaying,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    emphasized = true,
                    marqueeEnabled = playback.isPlaying,
                )
                CpText(
                    text = track?.artist ?: "CPPlayer",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    emphasized = true,
                )
                if (currentLyric.isNotBlank()) {
                    CpText(
                        text = currentLyric,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        emphasized = true,
                        isJapanese = isJapaneseLyrics,
                    )
                }
            }

            CpExpressiveConnectedIconCluster(
                actions = listOf(
                    CpConnectedIconAction(
                        icon = if (isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = s.player.favoriteTrack,
                        selected = isFavorite,
                        onClick = { WidgetActionDispatcher.dispatch(WidgetAction.TOGGLE_FAVORITE) },
                    ),
                ),
                buttonSize = 36.dp,
                containerColor = cpNestedSurface(),
                selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                selectedContentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            CpWavyProgress(
                progress = progress,
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
                waveFlowing = playback.isPlaying,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                CpText(
                    text = formatTimeMs(playback.positionMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                CpText(
                    text = formatTimeMs(playback.durationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WidgetTogglePillButton(
                icon = Icons.Rounded.Shuffle,
                contentDescription = s.player.shuffle,
                selected = playback.shuffleEnabled,
                onClick = { WidgetActionDispatcher.dispatch(WidgetAction.TOGGLE_SHUFFLE) },
            )
            CpExpressiveTransportCluster(
                isPlaying = playback.isPlaying,
                isBuffering = playback.isBuffering,
                onPrevious = { WidgetActionDispatcher.dispatch(WidgetAction.SKIP_PREVIOUS) },
                onTogglePlay = { WidgetActionDispatcher.dispatch(WidgetAction.TOGGLE_PLAY_PAUSE) },
                onNext = { WidgetActionDispatcher.dispatch(WidgetAction.SKIP_NEXT) },
                compact = true,
                buttonHeight = 52.dp,
                modifier = Modifier.weight(1f),
            )
            WidgetTogglePillButton(
                icon = if (playback.repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                contentDescription = s.player.repeat,
                selected = playback.repeatMode != RepeatMode.OFF,
                onClick = { WidgetActionDispatcher.dispatch(WidgetAction.CYCLE_REPEAT) },
            )
        }
    }
}

@Composable
private fun SquareTileWidgetLayout(
    s: CpStrings,
    playback: PlaybackUiState,
    currentLyric: String,
    isJapaneseLyrics: Boolean,
    coverCorner: Dp,
    alwaysOnTop: Boolean,
    onCyclePreset: () -> Unit,
    onTogglePin: () -> Unit,
    onOpenMainWindow: () -> Unit,
    onClose: () -> Unit,
    dragModifier: Modifier,
) {
    val track = playback.currentTrack
    val progress = if (playback.durationMs > 0L) {
        (playback.positionMs.toFloat() / playback.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Column(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.weight(1f).height(20.dp).then(dragModifier))
            WidgetWindowToolbar(
                s = s,
                alwaysOnTop = alwaysOnTop,
                onCyclePreset = onCyclePreset,
                onTogglePin = onTogglePin,
                onOpenMainWindow = onOpenMainWindow,
                onClose = onClose,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            WidgetArtworkThumb(
                coverUrl = track?.coverUrl,
                size = 86.dp,
                corner = coverCorner,
                isPlaying = playback.isPlaying,
                onClick = onOpenMainWindow,
            )

            // 右上块：M3E 形变大播放/暂停块
            val playBlockCorner by animateDpAsState(
                targetValue = if (playback.isPlaying) 18.dp else 43.dp,
                animationSpec = CpMotion.spatialFast(),
                label = "squareWidgetPlayCorner",
            )
            Surface(
                onClick = { WidgetActionDispatcher.dispatch(WidgetAction.TOGGLE_PLAY_PAUSE) },
                modifier = Modifier
                    .weight(1f)
                    .height(86.dp)
                    .cpPressScale(pressedScale = 0.94f),
                shape = RoundedCornerShape(playBlockCorner),
                color = MaterialTheme.colorScheme.tertiaryFixedDim,
                contentColor = MaterialTheme.colorScheme.onTertiaryFixed,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (playback.isBuffering) {
                        CpLoadingIndicator(
                            modifier = Modifier.size(28.dp),
                            color = MaterialTheme.colorScheme.onTertiaryFixed,
                        )
                    } else {
                        Icon(
                            imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = s.player.playOrPause(playback.isPlaying),
                            modifier = Modifier.size(34.dp),
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            CpText(
                text = track?.name ?: s.messageNotify.trayNothingPlaying,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                emphasized = true,
                marqueeEnabled = playback.isPlaying,
            )
            CpText(
                text = currentLyric.ifBlank { track?.artist ?: "CPPlayer" },
                style = MaterialTheme.typography.bodySmall,
                color = if (currentLyric.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                emphasized = true,
                isJapanese = currentLyric.isNotBlank() && isJapaneseLyrics,
            )
        }

        CpWavyProgress(
            progress = progress,
            modifier = Modifier.fillMaxWidth().height(12.dp),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
            waveFlowing = playback.isPlaying,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                onClick = { WidgetActionDispatcher.dispatch(WidgetAction.SKIP_PREVIOUS) },
                modifier = Modifier.weight(1f).height(34.dp).cpPressScale(pressedScale = 0.95f),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = s.player.previousTrack, modifier = Modifier.size(20.dp))
                }
            }
            Surface(
                onClick = { WidgetActionDispatcher.dispatch(WidgetAction.SKIP_NEXT) },
                modifier = Modifier.weight(1f).height(34.dp).cpPressScale(pressedScale = 0.95f),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = s.player.nextTrack, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun WidgetDragCaption(
    label: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(
            modifier = Modifier.size(width = 18.dp, height = 4.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
            content = {},
        )
        CpText(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun WidgetWindowToolbar(
    s: CpStrings,
    alwaysOnTop: Boolean,
    onCyclePreset: () -> Unit,
    onTogglePin: () -> Unit,
    onOpenMainWindow: () -> Unit,
    onClose: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        SmallToolbarIcon(
            icon = Icons.Rounded.DashboardCustomize,
            contentDescription = s.appearance.desktopWidgetPreset,
            onClick = onCyclePreset,
        )
        SmallToolbarIcon(
            icon = if (alwaysOnTop) Icons.Filled.PushPin else Icons.Outlined.PushPin,
            contentDescription = if (alwaysOnTop) s.player.miniModeUnpin else s.player.miniModePin,
            selected = alwaysOnTop,
            onClick = onTogglePin,
        )
        SmallToolbarIcon(
            icon = Icons.AutoMirrored.Rounded.OpenInNew,
            contentDescription = s.messageNotify.trayShowWindow,
            onClick = onOpenMainWindow,
        )
        SmallToolbarIcon(
            icon = Icons.Filled.Close,
            contentDescription = s.common.close,
            isDanger = true,
            onClick = onClose,
        )
    }
}

@Composable
private fun SmallToolbarIcon(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    selected: Boolean = false,
    isDanger: Boolean = false,
) {
    val bg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        animationSpec = CpMotion.effectsFast(),
        label = "widgetToolbarBg",
    )
    val fg by animateColorAsState(
        targetValue = when {
            isDanger -> MaterialTheme.colorScheme.error
            selected -> MaterialTheme.colorScheme.onPrimaryContainer
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = CpMotion.effectsFast(),
        label = "widgetToolbarFg",
    )
    Surface(
        onClick = onClick,
        modifier = Modifier.size(22.dp).cpPressScale(pressedScale = 0.90f),
        shape = MaterialTheme.shapes.small,
        color = bg,
        contentColor = fg,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(13.dp))
        }
    }
}

@Composable
private fun WidgetArtworkThumb(
    coverUrl: String?,
    size: Dp,
    corner: Dp,
    isPlaying: Boolean,
    onClick: () -> Unit,
) {
    val shape = remember(corner) { RoundedCornerShape(corner) }
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .clickable(onClick = onClick),
    ) {
        CpArtworkImage(
            request = rememberCoverImageRequest(coverUrl, targetPx = 256, placeholderBucketPx = 128),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            placeholderCorner = corner,
            modifier = Modifier.fillMaxSize(),
        )
        CpPlayingEqualizer(
            modifier = Modifier.align(Alignment.BottomStart).padding(4.dp),
            isPlaying = isPlaying,
        )
    }
}

@Composable
private fun WidgetTonalIconButton(
    icon: ImageVector,
    contentDescription: String,
    size: Dp,
    iconSize: Dp,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(size).cpPressScale(pressedScale = 0.92f),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(iconSize))
        }
    }
}

@Composable
private fun WidgetTogglePillButton(
    icon: ImageVector,
    contentDescription: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else cpNestedSurface(),
        animationSpec = CpMotion.effectsFast(),
        label = "widgetToggleBg",
    )
    val fg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = CpMotion.effectsFast(),
        label = "widgetToggleFg",
    )
    val corner by animateDpAsState(
        targetValue = if (selected) 14.dp else 20.dp,
        animationSpec = CpMotion.spatialFast(),
        label = "widgetToggleCorner",
    )
    Surface(
        onClick = onClick,
        modifier = Modifier.size(width = 40.dp, height = 52.dp).cpPressScale(pressedScale = 0.93f),
        shape = RoundedCornerShape(corner),
        color = bg,
        contentColor = fg,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(19.dp))
        }
    }
}
