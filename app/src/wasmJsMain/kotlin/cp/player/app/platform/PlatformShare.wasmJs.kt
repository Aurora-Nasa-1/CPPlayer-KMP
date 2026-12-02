package cp.player.app.platform

import kotlinx.browser.window

actual fun shareText(text: String) {
    runCatching { window.navigator.clipboard.writeText(text) }
}
