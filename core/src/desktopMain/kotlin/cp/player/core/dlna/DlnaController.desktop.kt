package cp.player.core.dlna

import cp.player.core.util.PlatformContext

actual fun createDlnaController(context: PlatformContext?): DlnaController = JvmDlnaController()
