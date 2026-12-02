package cp.player.core.pluginrepo

import cp.player.core.util.PlatformContext
import cp.player.core.util.createHttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText

private class WebPluginRepositoryIO : PluginRepositoryIO {
    private val client = createHttpClient()
    private val catalogCache = HashMap<String, String>()

    override suspend fun fetchCatalog(url: String): String =
        client.get(url).bodyAsText()

    override suspend fun cachedCatalog(url: String): String? = catalogCache[url]

    override suspend fun cacheCatalog(url: String, text: String) {
        catalogCache[url] = text
    }

    override suspend fun preparePackage(
        plugin: RepositoryPlugin,
        artifact: PluginArtifact,
        onProgress: (PluginInstallPhase, Long) -> Unit,
    ): String = throw UnsupportedOperationException("Web/Wasm 端暂不支持在线安装本地插件包")

    override suspend fun discardPackage(path: String) {}

    override fun close() {
        runCatching { client.close() }
    }
}

actual fun createPluginRepositoryIO(context: PlatformContext): PluginRepositoryIO =
    WebPluginRepositoryIO()

actual fun currentPluginTarget(): PluginTarget =
    PluginTarget(
        platform = "web",
        arch = "wasm32",
        runtimes = setOf("js"),
        nativeExports = emptySet(),
        features = emptySet(),
        installable = false,
    )
