package cp.player.app

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import cp.player.app.version.AppVersion
import cp.player.core.MusicBackend
import cp.player.core.util.PlatformContext
import cp.player.core.util.defaultSettingsStorage
import kotlinx.browser.document

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    AppVersion.init(
        versionName = "1.9.4",
        versionCode = 1_009_004,
        gitSha = "wasm",
        isDesktop = false,
        releaseChannel = "stable",
        isDesktopRun = false,
    )
    MusicBackend.init(
        context = PlatformContext(),
        settings = defaultSettingsStorage(),
        applicationVersionName = AppVersion.versionName,
    )
    AppModel.markInitialized()

    val body = document.body ?: return
    ComposeViewport(body) {
        App()
    }
}
