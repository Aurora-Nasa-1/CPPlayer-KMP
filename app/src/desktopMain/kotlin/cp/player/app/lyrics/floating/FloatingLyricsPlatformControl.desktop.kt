package cp.player.app.lyrics.floating

import cp.player.app.platform.DesktopTrayState
import cp.player.app.ui.component.DesktopLyricsOverlay

actual object FloatingLyricsPlatformControl {
    actual val isSupported: Boolean = true
    actual val isDesktopWindow: Boolean = true
    actual val requiresOverlayPermission: Boolean = false

    actual fun hasOverlayPermission(): Boolean = true

    actual fun requestOverlayPermission() = Unit

    actual fun applyConfig(config: FloatingLyricsConfig) {
        DesktopLyricsOverlay.syncFromConfig(config)
        // 锁定进入鼠标穿透后，浮窗本身不再接收点击；确保系统托盘已安装，
        // 保证用户随时能从托盘右键菜单解锁悬浮歌词。
        if (config.enabled && config.locked) {
            DesktopTrayState.ensureInstalled()
        }
    }

    actual fun resetPosition() {
        DesktopLyricsOverlay.requestResetPosition()
    }
}
