package cp.player.app.widget

import java.util.concurrent.atomic.AtomicReference

/**
 * Android 侧小组件宿主桥接。
 *
 * 实际的 Glance/AppWidget 更新器由 `app-android` 模块在 `Application.onCreate` 注册，
 * 避免 `:app` 库模块反向耦合 `MainActivity` 与 Android Launcher 资源 ID。
 */
actual object PlatformWidgetHost {

    interface Sink {
        fun onSnapshot(snapshot: WidgetPlaybackSnapshot)
        fun onRequestRefresh()
    }

    private val sinkRef = AtomicReference<Sink?>(null)

    @Volatile
    private var pendingSnapshot: WidgetPlaybackSnapshot? = null

    fun registerSink(sink: Sink) {
        sinkRef.set(sink)
        pendingSnapshot?.let { sink.onSnapshot(it) }
    }

    actual fun pushSnapshot(snapshot: WidgetPlaybackSnapshot) {
        pendingSnapshot = snapshot
        sinkRef.get()?.onSnapshot(snapshot)
    }

    actual fun requestRefresh() {
        sinkRef.get()?.onRequestRefresh()
    }
}
