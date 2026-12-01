package cp.player.core.playback

import cp.player.core.util.PlatformContext

actual fun createStreamLocalizer(context: PlatformContext): StreamLocalizer = NoOpStreamLocalizer
