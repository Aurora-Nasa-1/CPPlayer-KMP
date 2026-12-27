package cp.player.app.ui.screen

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.CpConnectedIconAction
import cp.player.app.ui.component.CpExpressiveConnectedIconCluster
import cp.player.app.ui.component.CpExpressiveTransportCluster
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpTrackMorphArtwork
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LyricContent
import cp.player.app.ui.component.PlayerMoreSheets
import cp.player.app.ui.component.PlayerSheet
import cp.player.app.ui.component.PlayerTimeline
import cp.player.app.ui.component.QueueContent
import cp.player.app.ui.component.TrackArtistText
import cp.player.app.ui.component.cpFluidBackground
import cp.player.app.ui.component.rememberActiveProviderSupports
import cp.player.app.ui.component.rememberPlayerMoreSheetState
import cp.player.app.ui.component.rememberPlayerModeBarSegments
import cp.player.app.ui.component.rememberPlayerPanels
import cp.player.app.ui.component.rememberResolvedCoverShapeIndex
import cp.player.app.ui.model.MobilePlayerStyle
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.theme.rememberCpCornerShape
import cp.player.core.playback.PlaybackUiState
import cp.player.core.provider.ProviderCapability
import kotlinx.coroutines.flow.Flow

private enum class LandscapePanel { Lyrics, Queue, Comments }

@Composable
internal fun LandscapePlayerScreen(
    state: PlaybackUiState,
    positionFlow: Flow<Long>,
    initialPositionMs: Long,
    onBack: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrev: () -> Unit,
    onRepeat: () -> Unit,
    onShuffle: () -> Unit,
    onLike: () -> Unit,
    onPlayAt: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onRemoveQueue: (Int) -> Unit,
    onClearQueue: () -> Unit,
    transitionRunning: Boolean = false,
    artworkModifier: Modifier = Modifier,
    titleModifier: Modifier = Modifier,
    artistModifier: Modifier = Modifier,
) {
    val track = state.currentTrack ?: return
    val s = cpStrings()
    val colors = MaterialTheme.colorScheme
    val navigator = LocalAppNavigator.current
    val sheets = rememberPlayerMoreSheetState()
    val fluid by AppModel.fluidBackgroundFlow.collectAsState()
    val config by AppModel.mobilePlayerCustomConfigFlow.collectAsState()
    val supportsComments = rememberActiveProviderSupports(ProviderCapability.COMMENTS)
    val panes = rememberPlayerPanels()
    var sheet by panes.sheet
    var lyricsExpanded by panes.lyrics
    val panel = when {
        sheet == PlayerSheet.Queue -> LandscapePanel.Queue
        sheet == PlayerSheet.Comments && supportsComments -> LandscapePanel.Comments
        lyricsExpanded -> LandscapePanel.Lyrics
        else -> null
    }

    fun togglePanel(target: LandscapePanel) {
        val next = target.takeUnless { it == panel }
        lyricsExpanded = next == LandscapePanel.Lyrics
        sheet = when (next) {
            LandscapePanel.Queue -> PlayerSheet.Queue
            LandscapePanel.Comments -> PlayerSheet.Comments
            else -> null
        }
    }

    val expressive = config.style == MobilePlayerStyle.Expressive
    val heading: @Composable (Boolean) -> Unit = { allowLarge ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 播放和进度区先测量。按剩余高度选择双行或并排标题，保留歌手的跳转操作。
            BoxWithConstraints(Modifier.weight(1f)) {
                val type = MaterialTheme.typography
                val density = LocalDensity.current
                val hasArtist = track.artist.isNotBlank()
                val large = allowLarge && maxHeight >= with(density) {
                    type.headlineSmall.lineHeight.toDp() + if (hasArtist) type.bodyLarge.lineHeight.toDp() else 0.dp
                }
                val inline = hasArtist && maxHeight < with(density) {
                    type.titleMedium.lineHeight.toDp() + type.bodyMedium.lineHeight.toDp()
                }
                val title: @Composable (Modifier) -> Unit = { slot ->
                    CpText(
                        track.name,
                        modifier = slot.then(titleModifier),
                        style = if (large) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
                        color = colors.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        emphasized = true,
                        maxLines = 1,
                        marqueeEnabled = state.isPlaying && !transitionRunning,
                    )
                }
                val artist: @Composable (Modifier) -> Unit = { slot ->
                    TrackArtistText(
                        track = track,
                        modifier = slot.then(artistModifier),
                        onArtistClick = { navigator.push(AppRoute.UserProfile(it.id, it.name, it.resourceId)) },
                        style = if (large) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                if (inline) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        title(Modifier.weight(0.62f))
                        artist(Modifier.weight(0.38f))
                    }
                } else {
                    Column {
                        title(Modifier)
                        if (hasArtist) artist(Modifier)
                    }
                }
            }
            if (!expressive) {
                IconButton(onClick = onLike) {
                    Icon(
                        if (state.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        if (state.isFavorite) s.player.unfavoriteTrack else s.player.favoriteTrack,
                        modifier = Modifier.size(CpSpacing.playerFavoriteIcon),
                        tint = if (state.isFavorite) colors.primary else colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
    val shapeIndex = rememberResolvedCoverShapeIndex(track.id, config.coverShapeMode, config.coverFixedShapeIndex)
    val cover: @Composable (Dp) -> Unit = { size ->
        val coverModifier = Modifier.size(size).then(artworkModifier).then(
            if (expressive) Modifier.clickable(onClickLabel = s.player.togglePosterMode) {
                AppModel.updateMobilePlayerCustomConfig { it.copy(posterMode = !it.posterMode) }
            } else Modifier,
        )
        if (expressive && config.posterMode) {
            CpTrackMorphArtwork(
                trackKey = track.id,
                isBuffering = state.isBuffering,
                isPlaying = state.isPlaying,
                fixedPolygonIndex = shapeIndex,
                modifier = coverModifier,
            ) {
                Artwork(track.coverUrl, Modifier.fillMaxSize(), size)
            }
        } else {
            val shape = rememberCpCornerShape(config.coverCornerDp.coerceIn(8, 40).dp)
            Artwork(track.coverUrl, coverModifier.shadow(config.coverElevationDp.coerceIn(0, 32).dp, shape).clip(shape), size)
        }
    }
    val transport: @Composable (Float, Dp) -> Unit = { scale, height ->
        PlayerTimeline(
            state, positionFlow, initialPositionMs, onSeek,
            expressiveStyle = expressive,
            useWavy = config.useWavySeekBar,
            showTimeLabels = height >= 168.dp,
        )
        if (expressive) {
            CpExpressiveTransportCluster(
                isPlaying = state.isPlaying,
                isBuffering = state.isBuffering,
                onPrevious = onSkipPrev,
                onTogglePlay = onTogglePlay,
                onNext = onSkipNext,
                buttonHeight = (64.dp * scale * config.controlsScale)
                    .coerceAtMost(if (height < 224.dp) 56.dp else 84.dp),
            )
        } else {
            PlayerTransportRow(
                state = state,
                onTogglePlay = onTogglePlay,
                onSkipNext = onSkipNext,
                onSkipPrev = onSkipPrev,
                onRepeat = onRepeat,
                onShuffle = onShuffle,
                scale = scale,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    Box(
        Modifier.fillMaxSize().cpFluidBackground(
            enabled = fluid,
            fallback = Brush.verticalGradient(listOf(colors.surfaceContainerHigh, colors.surface)),
            pauseShaderAnimation = transitionRunning,
            coverUrl = track.coverUrl,
            playing = state.isPlaying,
        ).windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
            val tight = maxHeight / LocalDensity.current.fontScale.coerceAtLeast(1f) < 360.dp
            val outerGap = if (maxHeight < 300.dp) 0.dp else 8.dp
            val bodyHeight = (maxHeight - CpSpacing.touchTarget - outerGap).coerceAtLeast(1.dp)
            val controlGap = if (bodyHeight < 228.dp) 0.dp else 4.dp
            val gutter = if (maxWidth < 600.dp) 16.dp else 28.dp
            val closedCover = minOf(bodyHeight - 8.dp, maxWidth * 0.42f, 288.dp).coerceAtLeast(1.dp)
            val closedControls = minOf(376.dp, (maxWidth - closedCover - gutter).coerceAtLeast(1.dp))
            val groupWidth = if (panel == null) closedCover + gutter + closedControls else minOf(maxWidth, 840.dp)

            Column(
                Modifier.widthIn(max = groupWidth).fillMaxWidth().height(bodyHeight + CpSpacing.touchTarget),
            ) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.KeyboardArrowDown, s.player.collapsePlayer, tint = colors.onSurface)
                    }
                    if (expressive) {
                        val modes = rememberPlayerModeBarSegments(state, onShuffle, onRepeat, onLike)
                        CpExpressiveConnectedIconCluster(
                            actions = modes.map { mode ->
                                CpConnectedIconAction(mode.icon, mode.contentDescription, mode.onClick, mode.active)
                            },
                        )
                    }
                    val panels = buildList {
                        add(
                            CpConnectedIconAction(
                                icon = Icons.Rounded.Lyrics,
                                contentDescription = s.player.showLyrics,
                                onClick = { togglePanel(LandscapePanel.Lyrics) },
                                selected = panel == LandscapePanel.Lyrics,
                            ),
                        )
                        add(
                            CpConnectedIconAction(
                                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                                contentDescription = s.player.showQueue,
                                onClick = { togglePanel(LandscapePanel.Queue) },
                                selected = panel == LandscapePanel.Queue,
                            ),
                        )
                        if (supportsComments) {
                            add(
                                CpConnectedIconAction(
                                    icon = Icons.AutoMirrored.Rounded.Comment,
                                    contentDescription = s.player.showComments,
                                    onClick = { togglePanel(LandscapePanel.Comments) },
                                    selected = panel == LandscapePanel.Comments,
                                ),
                            )
                        }
                        if (panel == LandscapePanel.Lyrics) {
                            add(
                                CpConnectedIconAction(
                                    icon = Icons.Rounded.Translate,
                                    contentDescription = if (config.showTranslation) s.player.closeLyricsTranslation else s.player.lyricsTranslation,
                                    onClick = {
                                        AppModel.updateMobilePlayerCustomConfig { it.copy(showTranslation = !it.showTranslation) }
                                    },
                                    selected = config.showTranslation,
                                ),
                            )
                        }
                        add(CpConnectedIconAction(Icons.Rounded.MoreHoriz, s.player.more, { sheets.showMoreMenu = true }))
                    }
                    CpExpressiveConnectedIconCluster(actions = panels)
                }
                Row(
                    Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(gutter),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (panel == null) {
                        cover(closedCover)
                        Column(
                            Modifier.weight(1f).fillMaxHeight(),
                            verticalArrangement = Arrangement.spacedBy(controlGap, Alignment.CenterVertically),
                        ) {
                            Box(Modifier.weight(1f, fill = false)) { heading(true) }
                            transport((closedControls / 244.dp).coerceIn(0.76f, 1f), bodyHeight)
                        }
                    } else {
                        val controlWidth = (groupWidth * 0.42f).coerceIn(180.dp, 320.dp)
                        Column(
                            Modifier.widthIn(max = controlWidth).weight(0.42f, fill = false).fillMaxHeight(),
                            verticalArrangement = Arrangement.spacedBy(controlGap, Alignment.CenterVertically),
                        ) {
                            BoxWithConstraints(Modifier.weight(1f, fill = false).fillMaxWidth()) {
                                if (tight || maxHeight < 156.dp) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        cover(CpSpacing.touchTarget)
                                        Box(Modifier.weight(1f)) { heading(false) }
                                    }
                                } else {
                                    val coverSize = minOf(controlWidth * 0.62f, maxHeight - 84.dp)
                                    Column {
                                        Box(Modifier.fillMaxWidth().padding(bottom = 4.dp)) { cover(coverSize) }
                                        heading(false)
                                    }
                                }
                            }
                            transport((controlWidth / 244.dp).coerceIn(0.70f, 0.94f), bodyHeight)
                        }
                        AnimatedContent(
                            targetState = panel,
                            modifier = Modifier.weight(0.58f).fillMaxHeight().clip(MaterialTheme.shapes.large),
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "landscapePlayerPanel",
                        ) { active ->
                            when (active) {
                                LandscapePanel.Lyrics -> LyricContent(
                                    state = state,
                                    positionFlow = positionFlow,
                                    initialPositionMs = initialPositionMs,
                                    showTranslation = config.showTranslation,
                                    onSeek = onSeek,
                                    lineFontSize = if (tight) 20.sp else 24.sp,
                                    onChangeSource = { navigator.push(AppRoute.LyricsPluginSettings) },
                                )
                                LandscapePanel.Queue -> {
                                    val aiConfig by cp.player.core.ai.AiConfigManager.instance.configFlow.collectAsState()
                                    val queueContinuing by cp.player.app.AppModel.queueContinueLoadingFlow.collectAsState()
                                    val queueContinueEnabled = aiConfig.isFeatureEnabled(cp.player.core.ai.AiFeatureId.QUEUE_CONTINUE)
                                    QueueContent(
                                        queue = state.queue,
                                        currentIndex = state.currentIndex,
                                        onPlayAt = onPlayAt,
                                        onRemove = onRemoveQueue,
                                        onMove = onMove,
                                        onClear = onClearQueue,
                                        shuffleEnabled = state.shuffleEnabled,
                                        repeatMode = state.repeatMode,
                                        onShuffle = onShuffle,
                                        onRepeat = onRepeat,
                                        onContinueListening = if (queueContinueEnabled) ({ cp.player.app.AppModel.continueListeningWithAi() }) else null,
                                        isContinuingListening = queueContinuing,
                                        autoContinueEnabled = aiConfig.queueContinueAuto,
                                        onToggleAutoContinue = if (queueContinueEnabled) ({ cp.player.app.AppModel.toggleQueueContinueAuto() }) else null,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                LandscapePanel.Comments -> DesktopCommentContent(track.id)
                            }
                        }
                    }
                }
            }
        }
    }
    PlayerMoreSheets(state, sheets)
}
