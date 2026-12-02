package cp.player.app.ui.feedback

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

private val NoopHaptics = CpHaptics { }

@Composable
actual fun rememberPlatformHaptics(): CpHaptics = remember { NoopHaptics }
