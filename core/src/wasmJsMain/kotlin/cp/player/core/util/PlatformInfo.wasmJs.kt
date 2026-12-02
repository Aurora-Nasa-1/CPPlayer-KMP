package cp.player.core.util

actual object PlatformInfo {
    actual val isAndroid: Boolean = false
    actual val supportedAbis: List<String> = listOf("wasm32")

    actual fun modulesDirectory(context: PlatformContext): String = "/cpplayer/modules"

    actual fun downloadsDirectory(context: PlatformContext): String = "/cpplayer/downloads"

    actual fun dataDirectory(context: PlatformContext): String = "/cpplayer/data"
}
