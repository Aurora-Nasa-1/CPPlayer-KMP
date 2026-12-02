package cp.player.core.util

actual object PlatformInfo {
    actual val isAndroid: Boolean = false
    actual val supportedAbis: List<String> = run {
        val os = System.getProperty("os.name", "").lowercase()
        val arch = System.getProperty("os.arch", "").lowercase()
        when {
            arch == "aarch64" || arch == "arm64" ->
                if (os.contains("mac")) listOf("arm64", "aarch64", "x86_64") else listOf("arm64", "aarch64")
            arch == "x86_64" || arch == "amd64" -> listOf("x86_64", "amd64", "x86")
            arch.isNotBlank() -> listOf(arch, "x86_64")
            else -> listOf("x86_64", "amd64", "x86")
        }
    }

    actual fun modulesDirectory(context: PlatformContext): String =
        DesktopDataDir.directory("modules").absolutePath

    actual fun downloadsDirectory(context: PlatformContext): String =
        DesktopDataDir.directory("downloads").absolutePath

    actual fun dataDirectory(context: PlatformContext): String =
        DesktopDataDir.root().absolutePath
}