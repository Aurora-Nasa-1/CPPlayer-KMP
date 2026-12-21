package cp.player.app.ui.util

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * 轻量全局 UI 事件总线。
 *
 * 各 Screen / ScreenModel 通过 [notify] 发送一次性用户提示（收藏成功、已加入队列等），
 * 由 App 根层的 GlobalSnackbarHost 统一展示（位于页面栈与播放页覆盖层之上），
 * 避免每个页面各自维护 Snackbar 状态。
 */
object UiEvents {
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _createPlaylistEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val createPlaylistEvents: SharedFlow<Unit> = _createPlaylistEvents.asSharedFlow()

    // 弹层自己会给每个动作发一条反馈，页面回调里往往也有一条同样的提示。
    // 600ms 内相同文案只显示一次，避免 Snackbar 连着弹两遍。
    private var lastMessage: String? = null
    private var lastMessageAt: TimeMark? = null

    /** 发送一条一次性提示（非挂起；缓冲满时丢弃最旧语义由 tryEmit 失败静默处理）。 */
    fun notify(message: String) {
        val now = TimeSource.Monotonic.markNow()
        val previous = lastMessageAt
        if (message == lastMessage && previous != null && previous.elapsedNow() < 600.milliseconds) return
        lastMessage = message
        lastMessageAt = now
        _messages.tryEmit(message)
    }

    /** 触发打开新建歌单对话框。 */
    fun triggerCreatePlaylist() {
        _createPlaylistEvents.tryEmit(Unit)
    }
}
