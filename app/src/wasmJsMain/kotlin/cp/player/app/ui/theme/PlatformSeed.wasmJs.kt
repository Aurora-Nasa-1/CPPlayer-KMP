package cp.player.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

@Composable
actual fun supportsPlatformDynamicScheme(): Boolean = false

@Composable
actual fun platformDynamicScheme(dark: Boolean): ColorScheme? = null

actual fun platformAccentSeed(): Color? = null

actual fun platformWallpaperSeed(): Color? = null
