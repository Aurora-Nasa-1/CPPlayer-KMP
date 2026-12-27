package cp.player.app.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import cp.player.app.ui.util.KeyboardScrollPriority
import cp.player.app.ui.util.LocalKeyboardScrollPriority
import cp.player.app.ui.util.LocalKeyboardSurfaceActive
import cp.player.app.ui.util.QueueToggleRegistry
import cp.player.core.playback.PlaybackUiState

internal enum class PlayerSheet { Queue, Comments }

/** 面板由本次播放页持有，窄屏弹层与横屏侧栏在跨断点时共用同一份选择。 */
internal class PlayerPanels(
    val sheet: MutableState<PlayerSheet?>,
    val lyrics: MutableState<Boolean>,
)

private val LocalPlayerPanels = staticCompositionLocalOf<PlayerPanels?> { null }

@Composable
internal fun rememberPlayerPanels(): PlayerPanels {
    LocalPlayerPanels.current?.let { return it }
    val sheet = rememberSaveable { mutableStateOf<PlayerSheet?>(null) }
    val lyrics = rememberSaveable { mutableStateOf(false) }
    return remember(sheet, lyrics) { PlayerPanels(sheet, lyrics) }
}

@Composable
internal fun RegisterQueueToggle(priority: Int, onToggle: () -> Unit) {
    val active = LocalKeyboardSurfaceActive.current
    val toggle by rememberUpdatedState(onToggle)
    val entry = remember(priority) {
        QueueToggleRegistry.Entry(surfaceActive = active, priority = priority) { toggle() }
    }
    SideEffect { entry.surfaceActive = active }
    DisposableEffect(entry) {
        QueueToggleRegistry.register(entry)
        onDispose { QueueToggleRegistry.unregister(entry) }
    }
}

@Composable
internal fun PlayerPanelHost(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalPlayerPanels provides rememberPlayerPanels(), content = content)
}

@Composable
internal fun PlayerSecondarySheet(
    sheet: PlayerSheet?,
    state: PlaybackUiState,
    supportsComments: Boolean,
    onPlayAt: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onRemoveQueue: (Int) -> Unit,
    onClearQueue: () -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    onClose: () -> Unit,
) {
    if (sheet == null) return
    CompositionLocalProvider(
        LocalKeyboardSurfaceActive provides true,
        LocalKeyboardScrollPriority provides KeyboardScrollPriority.OVERLAY,
    ) {
        when (sheet) {
            PlayerSheet.Queue -> PlayerQueue(
                state = state,
                onPlayAt = onPlayAt,
                onRemove = onRemoveQueue,
                onMove = onMove,
                onClear = onClearQueue,
                onShuffle = onShuffle,
                onRepeat = onRepeat,
                onDismiss = onClose,
            )
            PlayerSheet.Comments -> if (supportsComments) {
                state.currentTrack?.let { ModernCommentBottomSheet(it.id, onClose) }
            }
        }
    }
}
