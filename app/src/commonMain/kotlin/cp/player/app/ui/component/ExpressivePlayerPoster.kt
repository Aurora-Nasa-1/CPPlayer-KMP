package cp.player.app.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.ui.model.MobilePlayerCustomConfig
import cp.player.app.ui.theme.CpText as PlayerType
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.ArtistSummary
import cp.player.core.music.TrackSummary
import cp.player.core.playback.PlaybackUiState

/**
 * 按标题和播放控件实际占用后的空间安排封面。横向排列时，封面不再与文字争夺高度。
 * 封面形状在布局分支外解析，连续拖动桌面窗口时不会重新抽取曲目的形状。
 */
@Composable
internal fun ExpressivePlayerPoster(
    track: TrackSummary,
    state: PlaybackUiState,
    config: MobilePlayerCustomConfig,
    onArtistClick: ((ArtistSummary) -> Unit)?,
    onToggleStyle: (() -> Unit)?,
    modifier: Modifier = Modifier,
    artworkModifier: Modifier = Modifier,
    titleModifier: Modifier = Modifier,
    artistModifier: Modifier = Modifier,
) {
    val shapeIndex = rememberResolvedCoverShapeIndex(
        trackId = track.id,
        mode = config.coverShapeMode,
        fixedIndex = config.coverFixedShapeIndex,
    )
    val artwork: @Composable (Dp) -> Unit = { size ->
        CpTrackMorphArtwork(
            trackKey = track.id,
            isBuffering = state.isBuffering,
            fixedPolygonIndex = shapeIndex,
            isPlaying = state.isPlaying,
            modifier = Modifier
                .size(size)
                .then(artworkModifier)
                .then(if (onToggleStyle != null) Modifier.clickable(onClick = onToggleStyle) else Modifier)
                .testTag("player-artwork"),
        ) {
            CpArtworkImage(
                request = rememberCoverImageRequest(track.coverUrl, targetSizeDp = size, placeholderBucketPx = 128),
                contentDescription = track.album ?: track.name,
                contentScale = ContentScale.Crop,
                placeholderCorner = 0.dp,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val textHeight = maxHeight / fontScale
        val inline = textHeight < 148.dp || maxHeight < 200.dp || (maxWidth > maxHeight * 1.55f && maxHeight < 320.dp)
        val spacious = textHeight >= 380.dp && maxWidth >= 320.dp
        val largeTitle = spacious && maxWidth >= 400.dp
        val wrapTitle = if (inline) textHeight >= 114.dp else textHeight >= 240.dp
        val metadata: @Composable (Modifier) -> Unit = { contentModifier ->
            Column(
                modifier = contentModifier,
                verticalArrangement = Arrangement.spacedBy(if (spacious) 4.dp else 2.dp),
            ) {
                CpText(
                    text = track.name,
                    modifier = Modifier.fillMaxWidth().then(titleModifier).testTag("player-track-title"),
                    style = when {
                        inline || fontScale > 1.5f -> PlayerType.titleLargeEmphasized
                        largeTitle -> PlayerType.displaySmallEmphasized
                        spacious -> PlayerType.headlineLargeEmphasized
                        else -> PlayerType.headlineMediumEmphasized
                    },
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = if (wrapTitle) 2 else 1,
                    autoSize = if (inline) CpTextAutoSize(minFontSize = 18.sp, stepSize = 1.sp) else null,
                    emphasized = !wrapTitle,
                )
                TrackArtistText(
                    track = track,
                    onArtistClick = onArtistClick,
                    modifier = Modifier.then(artistModifier).testTag("player-track-artist"),
                    style = if (inline) PlayerType.titleSmallEmphasized else PlayerType.titleMediumEmphasized,
                    color = MaterialTheme.colorScheme.primary,
                    reveal = CpTextReveal.Marquee,
                )
                if (spacious || (inline && textHeight >= 98.dp)) {
                    track.album?.takeIf(String::isNotBlank)?.let { album ->
                        CpText(
                            text = album,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        if (inline) {
            val artSize = minOf(maxWidth * 0.34f, maxHeight, 156.dp).coerceAtLeast(CpSpacing.touchTarget)
            Row(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(if (maxWidth < 320.dp) 12.dp else 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                artwork(artSize)
                metadata(Modifier.weight(1f))
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(if (spacious) 20.dp else 12.dp),
            ) {
                BoxWithConstraints(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    val coverWidth = maxWidth * config.coverScale.coerceIn(0.55f, 0.95f)
                    artwork(minOf(coverWidth, maxHeight, 480.dp))
                }
                metadata(Modifier.fillMaxWidth())
            }
        }
    }
}
