package cp.player.app.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import cp.player.app.ui.util.KeyboardScrollPriority
import cp.player.app.ui.util.LocalKeyboardScrollPriority
import cp.player.app.ui.util.LocalKeyboardSurfaceActive
import cp.player.core.playback.PlaybackUiState

internal enum class PlayerSheet { Queue, Comments }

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
            PlayerSheet.Queue -> {
                val aiConfig by cp.player.core.ai.AiConfigManager.instance.configFlow.collectAsState()
                val queueContinuing by cp.player.app.AppModel.queueContinueLoadingFlow.collectAsState()
                val queueContinueEnabled = aiConfig.isFeatureEnabled(cp.player.core.ai.AiFeatureId.QUEUE_CONTINUE)
                QueueBottomSheet(
                    queue = state.queue,
                    currentIndex = state.currentIndex,
                    onPlayAt = onPlayAt,
                    onRemove = onRemoveQueue,
                    onMove = onMove,
                    onClear = onClearQueue,
                    onClose = onClose,
                    shuffleEnabled = state.shuffleEnabled,
                    repeatMode = state.repeatMode,
                    onShuffle = onShuffle,
                    onRepeat = onRepeat,
                    onContinueListening = if (queueContinueEnabled) ({ cp.player.app.AppModel.continueListeningWithAi() }) else null,
                    isContinuingListening = queueContinuing,
                    autoContinueEnabled = aiConfig.queueContinueAuto,
                    onToggleAutoContinue = if (queueContinueEnabled) ({ cp.player.app.AppModel.toggleQueueContinueAuto() }) else null,
                )
            }
            PlayerSheet.Comments -> if (supportsComments) {
                state.currentTrack?.let { ModernCommentBottomSheet(it.id, onClose) }
            }
        }
    }
}
