package cp.player.app.lyrics.floating

import cp.player.app.platform.floatinglyrics.AndroidFloatingLyricsBridge

actual object FloatingLyricsPlatformControl {
    actual val isSupported: Boolean = true
    actual val isDesktopWindow: Boolean = false
    actual val requiresOverlayPermission: Boolean = true

    actual fun hasOverlayPermission(): Boolean =
        AndroidFloatingLyricsBridge.hasOverlayPermission()

    actual fun requestOverlayPermission() {
        AndroidFloatingLyricsBridge.requestOverlayPermission()
    }

    actual fun applyConfig(config: FloatingLyricsConfig) {
        AndroidFloatingLyricsBridge.applyConfig(config)
    }

    actual fun resetPosition() {
        AndroidFloatingLyricsBridge.resetPosition()
    }
}
