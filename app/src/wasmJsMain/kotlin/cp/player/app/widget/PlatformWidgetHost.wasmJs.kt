package cp.player.app.widget

actual object PlatformWidgetHost {
    actual fun pushSnapshot(snapshot: WidgetPlaybackSnapshot) = Unit
    actual fun requestRefresh() = Unit
}
