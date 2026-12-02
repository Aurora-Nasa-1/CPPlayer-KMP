package cp.player.app.ui.component.video

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import cp.player.core.media.VideoScalingMode
import cp.player.core.playback.video.PlatformVideoPlayer

@Composable
actual fun VideoSurface(
    player: PlatformVideoPlayer,
    modifier: Modifier,
    scalingMode: VideoScalingMode,
) {
    Box(modifier = modifier.background(Color.Black))
}
