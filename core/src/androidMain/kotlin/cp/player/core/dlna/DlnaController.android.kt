package cp.player.core.dlna

import android.content.Context
import android.net.Uri
import android.net.wifi.WifiManager
import android.provider.OpenableColumns
import cp.player.core.util.PlatformContext
import cp.player.core.util.androidContext

actual fun createDlnaController(context: PlatformContext?): DlnaController {
    val appContext = context?.androidContext()?.applicationContext
    var multicastLock: WifiManager.MulticastLock? = null

    return JvmDlnaController(
        onAcquireMulticast = {
            if (appContext != null) {
                runCatching {
                    val wm = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                    val lock = multicastLock ?: wm?.createMulticastLock("cpplayer-dlna")?.apply {
                        setReferenceCounted(false)
                    }?.also { multicastLock = it }
                    if (lock?.isHeld == false) lock.acquire()
                }
            }
        },
        onReleaseMulticast = {
            runCatching { multicastLock?.takeIf { it.isHeld }?.release() }
        },
        contentOpener = appContext?.let { ctx ->
            { rawUri: String ->
                runCatching {
                    val uri = Uri.parse(rawUri)
                    val resolver = ctx.contentResolver
                    val stream = resolver.openInputStream(uri) ?: return@runCatching null
                    val mime = resolver.getType(uri)
                    val size = resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getLong(0).takeIf { it > 0L } else null
                    } ?: -1L
                    DlnaMediaProxy.ContentStream(stream, size, mime)
                }.getOrNull()
            }
        },
    )
}
