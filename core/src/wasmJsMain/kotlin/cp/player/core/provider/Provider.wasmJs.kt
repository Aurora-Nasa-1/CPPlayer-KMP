package cp.player.core.provider

import cp.player.core.util.PlatformContext

actual object ProviderFactory {
    actual fun create(
        manifest: ModuleManifest,
        moduleDir: String,
        context: PlatformContext?,
    ): BackendProvider? = null
}
