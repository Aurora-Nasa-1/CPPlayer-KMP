package cp.player.app.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.VerticalFloatingToolbar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.cpStrings

internal val LandscapePlaybackMargin = 8.dp

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal val LandscapePlaybackGutter = FloatingToolbarDefaults.ContainerSize + LandscapePlaybackMargin * 2

/** 给页面保留至少 400dp。横屏手机在进入平板导航断点前也可以使用侧栏。 */
@Composable
internal fun useLandscapePlaybackToolbar(): Boolean =
    isCompactHeight() && LocalWindowInfo.current.containerDpSize.width >= 400.dp + LandscapePlaybackGutter

/** 按系统栏、刘海与输入法让位后的高度排布，保留完整的 48dp 触控目标。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LandscapePlaybackToolbar(
    title: String,
    isPlaying: Boolean,
    isBuffering: Boolean,
    isFavorite: Boolean,
    progress: Float,
    onOpen: () -> Unit,
    onTogglePlay: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onFavorite: () -> Unit,
    modifier: Modifier = Modifier,
    cover: @Composable () -> Unit,
) {
    val s = cpStrings().player
    val target = 48.dp
    val inset = 8.dp
    BoxWithConstraints(modifier) {
        val slots = ((maxHeight - inset * 2) / target).toInt()
        if (slots < 1) return@BoxWithConstraints
        VerticalFloatingToolbar(expanded = true, contentPadding = PaddingValues(inset)) {
            IconButton(
                onClick = onOpen,
                modifier = Modifier.size(target).semantics { contentDescription = s.nowPlaying + " · " + title },
            ) {
                Box(Modifier.clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
                    cover()
                    CircularProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.size(46.dp),
                        strokeWidth = 2.dp,
                    )
                }
            }
            if (slots >= 5) {
                MiniBarIconButton(
                    Icons.Rounded.SkipPrevious, s.previousTrack, onPrevious,
                    size = target, iconSize = 24.dp,
                )
            }
            if (slots >= 2) {
                CpPlayPauseButton(isPlaying, onTogglePlay, size = target, isLoading = isBuffering)
            }
            if (slots >= 3) {
                MiniBarIconButton(
                    Icons.Rounded.SkipNext, s.nextTrack, onNext,
                    size = target, iconSize = 24.dp,
                )
            }
            if (slots >= 4) {
                MiniBarIconButton(
                    icon = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = if (isFavorite) s.unlike else s.like,
                    onClick = onFavorite,
                    size = target,
                    iconSize = 24.dp,
                    active = isFavorite,
                )
            }
        }
    }
}
