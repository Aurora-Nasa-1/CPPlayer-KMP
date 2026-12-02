package cp.player.core.provider

import cp.player.core.provider.typed.ManagedProviderRuntime
import cp.player.core.util.PlatformContext
import cp.player.sdk.HttpRequest
import cp.player.sdk.HttpResponse

actual object ProviderFactory {
    actual fun create(
        manifest: ModuleManifest,
        moduleDir: String,
        context: PlatformContext?,
    ): BackendProvider? = null
}

private class WebStubProviderRuntime : ManagedProviderRuntime {
    private val store = HashMap<String, ByteArray>()

    override suspend fun http(request: HttpRequest): HttpResponse =
        throw UnsupportedOperationException("Web/Wasm Provider runtime HTTP bridge not yet enabled")

    override suspend fun sha256(bytes: ByteArray): ByteArray = ByteArray(32)

    override suspend fun read(key: String): ByteArray? = store[key]?.copyOf()

    override suspend fun write(key: String, value: ByteArray?) {
        if (value == null) store.remove(key) else store[key] = value.copyOf()
    }

    override suspend fun close() {
        store.clear()
    }
}

internal actual fun createSdkRuntime(allowedOrigins: Set<String>): ManagedProviderRuntime =
    WebStubProviderRuntime()

internal actual fun createScopedSdkRuntime(
    allowedOrigins: Set<String>,
    cacheScopeKey: String,
): ManagedProviderRuntime = WebStubProviderRuntime()
