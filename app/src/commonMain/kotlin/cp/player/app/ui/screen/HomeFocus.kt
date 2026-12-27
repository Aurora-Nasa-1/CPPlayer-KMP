package cp.player.app.ui.screen

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.CpExpressiveArtwork
import cp.player.app.ui.component.CpPlayPauseButton
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpSplitButton
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpWavyProgress
import cp.player.app.ui.component.LocalContentLayout
import cp.player.app.ui.theme.CpText as Type
import cp.player.app.ui.theme.CpTypography
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.util.formatTimeMs
import cp.player.core.music.TrackSummary

internal fun showListeningPane(width: Dp, fontScale: Float): Boolean =
    width >= 800.dp && fontScale < 1.4f

internal fun homeFocusHeight(width: Dp, short: Boolean, split: Boolean): Dp = when {
    short -> 176.dp
    width < 540.dp -> 204.dp
    split -> 264.dp
    else -> 244.dp
}

internal fun listeningPaneWidth(width: Dp): Dp = (width * 0.36f).coerceIn(320.dp, 460.dp)

/**
 * 首页主操作始终对应卡片里的曲目。足够宽时，把当前队列放在独立的辅助栏，
 * 不用正在播放的封面替换日推封面。没有日推时允许直接从本地曲库开始。
 */
@Composable
internal fun HomeFocus(
    songs: List<TrackSummary>,
    actions: HomeActions,
    nowPlaying: State<NowPlayingSnapshot>? = null,
    local: Boolean = false,
    modifier: Modifier = Modifier,
) {
    if (songs.isEmpty() && !local) return
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val fontScale = LocalDensity.current.fontScale
        val short = LocalContentLayout.current?.short == true
        val sideWidth = listeningPaneWidth(maxWidth)
        val hasTrack by remember(nowPlaying) { derivedStateOf { nowPlaying?.value?.track != null } }
        val split = showListeningPane(maxWidth, fontScale) && hasTrack
        val minHeight = homeFocusHeight(maxWidth, short, split)
        Row(horizontalArrangement = Arrangement.spacedBy(CpSpacing.musicGap)) {
            FeaturedMix(
                songs = songs,
                actions = actions,
                modifier = Modifier.weight(1f).heightIn(min = minHeight),
            )
            if (split && nowPlaying != null) {
                ListeningPane(
                    nowPlaying = nowPlaying,
                    actions = actions,
                    modifier = Modifier.width(sideWidth).heightIn(min = minHeight),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FeaturedMix(songs: List<TrackSummary>, actions: HomeActions, modifier: Modifier) {
    val s = cpStrings()
    val lead = songs.firstOrNull()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val total = remember(songs) { songs.sumOf { it.durationMs } }
    val scheme = MaterialTheme.colorScheme
    val open = if (lead == null) actions.onOpenLocalLibrary else actions.onOpenDaily
    Surface(
        onClick = open,
        interactionSource = interaction,
        shape = MaterialTheme.shapes.extraLargeIncreased,
        color = scheme.primaryContainer,
        contentColor = scheme.onPrimaryContainer,
        modifier = modifier,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth(), propagateMinConstraints = true) {
            val scale = LocalDensity.current.fontScale
            val short = LocalContentLayout.current?.short == true
            val wide = maxWidth >= 540.dp && scale < 1.4f
            val roomy = maxWidth >= 720.dp && !short
            val showSmallArt = maxWidth >= 264.dp && scale < 1.6f
            val inset = when {
                short || maxWidth < 320.dp -> 16.dp
                wide -> 24.dp
                else -> 20.dp
            }
            val artSize = when {
                short -> (maxWidth * 0.28f).coerceAtMost(136.dp)
                wide -> (maxWidth * 0.32f).coerceAtMost(216.dp)
                else -> (maxWidth * 0.31f).coerceAtMost(144.dp)
            }
            val art: @Composable () -> Unit = {
                CpExpressiveArtwork(Modifier.size(artSize), active = pressed) {
                    if (lead?.coverUrl.isNullOrBlank()) {
                        Box(
                            Modifier.fillMaxSize().background(scheme.primary),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (lead == null) Icons.Rounded.FolderOpen else Icons.Rounded.Album,
                                contentDescription = null,
                                modifier = Modifier.size(artSize * 0.52f),
                                tint = scheme.onPrimary,
                            )
                        }
                    } else {
                        LandingArtwork(lead.coverUrl, Modifier.fillMaxSize())
                    }
                }
            }
            val copy: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(if (lead == null) Icons.Rounded.Headphones else Icons.Rounded.Equalizer, null, Modifier.size(20.dp))
                        CpText(
                            if (lead == null) s.home.localModeTitle else s.home.dailyTitle,
                            style = Type.labelLargeEmphasized,
                            maxLines = 2,
                        )
                    }
                    CpText(
                        lead?.name ?: s.home.localLibrary,
                        style = when {
                            roomy -> Type.displaySmallEmphasized
                            wide -> Type.headlineLargeEmphasized
                            scale >= 1.4f -> Type.titleLargeEmphasized
                            else -> Type.headlineSmallEmphasized
                        },
                        maxLines = 2,
                    )
                    if (lead != null) {
                        if (lead.artist.isNotBlank()) CpText(lead.artist, style = MaterialTheme.typography.bodyMedium)
                        val duration = if (total > 0) "  ·  ${formatTimeMs(total)}" else ""
                        CpText(
                            s.home.trackCount(songs.size) + duration,
                            style = CpTypography.timecode(MaterialTheme.typography.labelMedium),
                            maxLines = 2,
                        )
                    } else {
                        CpText(
                            if (wide) s.home.localModeNoteDesktop else s.home.localModeNoteMobile,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 4,
                        )
                    }
                }
            }
            val buttons: @Composable () -> Unit = {
                if (lead == null) {
                    Button(
                        onClick = open,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        CpText(s.home.openLocalLibrary, modifier = Modifier.weight(1f, fill = false), maxLines = 2)
                        Spacer(Modifier.width(8.dp))
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(20.dp))
                    }
                } else {
                    CpSplitButton(
                        onLeadingClick = { actions.onPlayDailyAt(0) },
                        leadingContent = {
                            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(24.dp))
                            Spacer(Modifier.width(6.dp))
                            CpText(s.library.playAll, style = Type.labelLargeEmphasized)
                        },
                        onTrailingClick = actions.onShuffleDaily,
                        trailingContent = { Icon(Icons.Rounded.Shuffle, s.home.shuffle, Modifier.size(22.dp)) },
                        colors = ButtonDefaults.buttonColors(),
                        trailingWidth = 60.dp,
                        modifier = Modifier.widthIn(max = 296.dp).fillMaxWidth().height(if (short) 48.dp else 56.dp),
                    )
                }
            }
            if (wide) {
                Row(
                    Modifier.padding(inset),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        copy()
                        buttons()
                    }
                    art()
                }
            } else {
                Column(Modifier.padding(inset), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(Modifier.weight(1f)) { copy() }
                        if (showSmallArt) art()
                    }
                    buttons()
                }
            }
        }
    }
}

@Composable
private fun ListeningPane(nowPlaying: State<NowPlayingSnapshot>, actions: HomeActions, modifier: Modifier) {
    val s = cpStrings()
    val currentTrack by remember(nowPlaying) { derivedStateOf { nowPlaying.value.track } }
    val playing by remember(nowPlaying) { derivedStateOf { nowPlaying.value.isPlaying } }
    val track = currentTrack ?: return
    Surface(
        onClick = actions.onOpenPlayer,
        modifier = modifier,
        shape = MaterialTheme.shapes.extraLarge,
        color = cpCardSurface(),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Equalizer, null, tint = MaterialTheme.colorScheme.primary)
                CpText(
                    if (playing) s.home.nowPlaying else s.home.paused,
                    style = Type.titleSmallEmphasized,
                    modifier = Modifier.weight(1f),
                )
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                LandingArtwork(track.coverUrl, Modifier.size(76.dp).clip(MaterialTheme.shapes.large))
                Column(Modifier.weight(1f)) {
                    CpText(track.name, style = Type.titleLargeEmphasized, maxLines = 2)
                    CpText(track.artist, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                ListeningProgress(nowPlaying, Modifier.weight(1f))
                CpPlayPauseButton(playing, actions.onTogglePlayPause, size = 56.dp)
            }
        }
    }
}

@Composable
private fun ListeningProgress(nowPlaying: State<NowPlayingSnapshot>, modifier: Modifier) {
    val snapshot = nowPlaying.value
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        CpWavyProgress(
            progress = if (snapshot.durationMs > 0L) snapshot.positionMs.toFloat() / snapshot.durationMs else 0f,
            modifier = Modifier.fillMaxWidth(),
            waveFlowing = snapshot.isPlaying,
        )
        CpText(
            formatTimeMs(snapshot.positionMs) + " / " +
                if (snapshot.durationMs > 0) formatTimeMs(snapshot.durationMs) else "--:--",
            style = CpTypography.timecode(MaterialTheme.typography.labelMedium),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
