package cp.player.app.widget

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

actual object PlatformWidgetHost {

    private val _latestSnapshot = MutableStateFlow(WidgetPlaybackSnapshot())
    val latestSnapshot: StateFlow<WidgetPlaybackSnapshot> = _latestSnapshot.asStateFlow()

    actual fun pushSnapshot(snapshot: WidgetPlaybackSnapshot) {
        _latestSnapshot.value = snapshot
    }

    actual fun requestRefresh() {
        _latestSnapshot.value = NowPlayingWidgetCoordinator.snapshotFlow.value
    }
}
