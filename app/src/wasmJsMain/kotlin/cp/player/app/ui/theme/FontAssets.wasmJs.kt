package cp.player.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.FontFamily

@Composable
internal actual fun rememberExternalGoogleSansFlexFamily(roundness: Int?): FontFamily? = FontFamily.SansSerif

@Composable
actual fun rememberAppFontFamilies(): AppFontFamilies = remember { AppFontFamilies.Empty }

@Composable
actual fun rememberFontPackStatuses(): List<FontPackStatus> = remember {
    AppFontPack.entries.map { FontPackStatus(it, FontPackPhase.MISSING) }
}

actual fun platformSupportsFontPacks(): Boolean = false

actual fun downloadFontPack(pack: AppFontPack) = Unit

actual fun removeFontPack(pack: AppFontPack) = Unit
