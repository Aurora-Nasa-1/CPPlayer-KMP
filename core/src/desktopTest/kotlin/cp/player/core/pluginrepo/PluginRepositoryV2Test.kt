package cp.player.core.pluginrepo

import cp.player.core.util.SettingsStorage
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PluginRepositoryV2Test {
    private class MemorySettings : SettingsStorage {
        val values = mutableMapOf<String, String>()
        override fun getString(key: String, default: String?) = values[key] ?: default
        override fun putString(key: String, value: String?) {
            if (value == null) values.remove(key) else values[key] = value
        }
        override fun remove(key: String) { values.remove(key) }
        override fun contains(key: String) = key in values
        override fun clear() = values.clear()
    }

    private class MemoryIO : PluginRepositoryIO {
        val responses = mutableMapOf<String, String>()
        var downloads = 0
        override suspend fun fetchCatalog(url: String): String = responses.getValue(url)
        override suspend fun cachedCatalog(url: String): String? = null
        override suspend fun cacheCatalog(url: String, text: String) = Unit
        override suspend fun preparePackage(
            plugin: RepositoryPlugin,
            artifact: PluginArtifact,
            onProgress: (PluginInstallPhase, Long) -> Unit,
        ): String {
            downloads++
            onProgress(PluginInstallPhase.VERIFYING, 0)
            return "verified-package.zip"
        }
        override suspend fun discardPackage(path: String) = Unit
    }

    private val jsArtifact = PluginArtifactV2(
        target = PluginArtifactTarget("any", "any"),
        runtime = "js",
        url = "https://example.org/demo.zip",
    )

    private fun release(
        version: String,
        appMin: String? = null,
        channel: String = "stable",
        status: String = "active",
        artifacts: List<PluginArtifactV2> = listOf(jsArtifact),
    ) = RepositoryReleaseV2(
        version = version,
        channel = channel,
        status = status,
        requires = PluginRequirementsV2(app = appMin?.let { PluginAppRange(min = it) }),
        artifacts = artifacts,
    )

    private fun catalog(vararg releases: RepositoryReleaseV2, kind: String = "provider") = PluginCatalogV2(
        repository = RepositoryDescriptorV2("io.example.catalog", "Example"),
        plugins = listOf(
            RepositoryPluginV2(
                id = "demo",
                publisher = "example",
                kind = kind,
                name = "Demo",
                releases = releases.toList(),
            ),
        ),
    )

    @Test
    fun `v2 selects the highest release compatible with the app version`() {
        val plugin = catalog(
            release("1.2.0", appMin = "1.10.0"),
            release("1.1.0", appMin = "1.8.0"),
        ).plugins.single()
        val host = PluginTarget("windows", "x64")
        assertEquals("1.1.0", plugin.selectRelease(host, "1.9.0").selected?.release?.version)
        assertEquals("1.2.0", plugin.selectRelease(host, "1.10.0").selected?.release?.version)
        assertNotNull(plugin.selectRelease(host, "1.7.9").incompatibility)
    }

    @Test
    fun `v2 channels and statuses are filters not guesses`() {
        val plugin = catalog(
            release("1.3.0", channel = "beta"),
            release("1.2.0", status = "yanked"),
            release("1.1.0"),
        ).plugins.single()
        val host = PluginTarget("windows", "x64")
        assertEquals("1.1.0", plugin.selectRelease(host, "2.0.0").selected?.release?.version)
        assertEquals("1.3.0", plugin.selectRelease(host, "2.0.0", channel = "beta").selected?.release?.version)
    }

    @Test
    fun `native package is filtered by exported ABI before download`() {
        val native = PluginArtifactV2(
            target = PluginArtifactTarget("windows", "x64"),
            runtime = "native",
            nativeExports = listOf("jni"),
            priority = 100,
            url = "https://example.org/demo.dll.zip",
        )
        val fallback = jsArtifact.copy(priority = 0)
        val plugin = catalog(release("1.0.0", artifacts = listOf(native, fallback))).plugins.single()

        val jniHost = PluginTarget("windows", "x64", nativeExports = setOf("jni"))
        assertEquals("native", plugin.selectRelease(jniHost, "2.0.0").selected?.artifact?.runtime)

        val nativeImage = PluginTarget("windows", "x64", nativeExports = setOf("c-abi-v1"))
        assertEquals("js", plugin.selectRelease(nativeImage, "2.0.0").selected?.artifact?.runtime)

        val noJs = PluginTarget(
            "windows", "x64",
            runtimes = setOf("native"),
            nativeExports = setOf("c-abi-v1"),
        )
        val failure = plugin.selectRelease(noJs, "2.0.0").incompatibility.orEmpty()
        assertTrue(failure.contains("Native package only exports", ignoreCase = true))
    }

    @Test
    fun `web host browses but never selects an installable package`() {
        val plugin = catalog(release("1.0.0")).plugins.single()
        val web = PluginTarget(
            platform = "web",
            arch = "wasm32",
            runtimes = setOf("js"),
            nativeExports = emptySet(),
            installable = false,
        )
        val selection = plugin.selectRelease(web, "2.0.0")
        assertNull(selection.selected)
        assertTrue(selection.incompatibility.orEmpty().contains("browsing"))
    }

    @Test
    fun `v2 parser drops unknown entries but keeps the valid plugin`() {
        val text = """
            {
              "schemaVersion": 2,
              "repository": { "id": "io.example.catalog", "name": "Example" },
              "plugins": [
                {
                  "id": "future-plugin",
                  "publisher": "example",
                  "kind": "future-kind",
                  "name": "Future",
                  "releases": []
                },
                {
                  "id": "demo",
                  "publisher": "example",
                  "kind": "provider",
                  "name": "Demo",
                  "releases": [
                    {
                      "version": "1.0.0",
                      "artifacts": [
                        {
                          "target": { "platform": "plan9", "arch": "mips" },
                          "runtime": "js",
                          "url": "https://example.org/bad.zip"
                        },
                        {
                          "target": { "platform": "any", "arch": "any" },
                          "runtime": "js",
                          "url": "https://example.org/good.zip"
                        }
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val parsed = PluginRepositoryService.parseCatalogDocument(text) as ParsedCatalog.V2
        assertEquals(listOf("provider:demo"), parsed.catalog.plugins.map { it.key })
        assertEquals(1, parsed.catalog.plugins.single().releases.single().artifacts.size)
        assertTrue(parsed.warnings.isNotEmpty())
    }

    @Test
    fun `revocation below marks older installed versions`() {
        val plugin = catalog(release("1.2.0"), release("1.1.0")).plugins.single()
            .copy(revocation = PluginRevocationV2(below = "1.2.0", reason = "old protocol"))
        assertEquals("revoked", plugin.statusOf("1.1.0"))
        assertEquals("active", plugin.statusOf("1.2.0"))
    }

    @Test
    fun `official v2 source falls back to v1 while v2 is not published`() {
        val v1 = Json.encodeToString(
            PluginCatalog(
                name = "Legacy",
                plugins = listOf(
                    RepositoryPlugin(
                        id = "demo",
                        kind = RepositoryPluginKind.PROVIDER,
                        name = "Demo",
                        version = "1.0.0",
                        artifacts = listOf(
                            PluginArtifact("any", runtime = "js", url = "https://example.org/demo.zip"),
                        ),
                    ),
                ),
            ),
        )
        val io = MemoryIO().apply {
            responses[PluginRepositoryService.V1_DEFAULT_CATALOG_URL] = v1
        }
        val service = PluginRepositoryService(
            settings = MemorySettings(),
            io = io,
            target = PluginTarget("windows", "x64"),
            installedPlugins = { emptyList() },
            defaultSources = listOf(
                PluginRepositorySource(PluginRepositoryService.DEFAULT_CATALOG_URL, "Default"),
            ),
        ) { _, _ -> PluginInstallOutcome() }
        kotlinx.coroutines.runBlocking {
            service.setNetworkEnabled(true)
            service.refresh()
            assertEquals(1, service.state.value.entries.size)
            assertEquals(1, service.state.value.sources.single().schemaVersion)
            assertNull(service.state.value.sourceErrors[PluginRepositoryService.DEFAULT_CATALOG_URL])
        }
    }

    @Test
    fun `service refreshes and installs from a v2 catalog`() {
        val source = "https://example.org/v2/index.json"
        val io = MemoryIO().apply {
            responses[source] = Json.encodeToString(catalog(release("1.0.0")))
        }
        var installed: RepositoryPlugin? = null
        val service = PluginRepositoryService(
            settings = MemorySettings(),
            io = io,
            target = PluginTarget("windows", "x64"),
            installedPlugins = { emptyList() },
        ) { plugin, _ ->
            installed = plugin
            PluginInstallOutcome()
        }
        kotlinx.coroutines.runBlocking {
            service.addSource(source)
            service.setNetworkEnabled(true)
            service.refresh()
            val entry = service.state.value.entries.single()
            assertNotNull(entry.v2)
            assertEquals("1.0.0", entry.plugin.version)
            service.install(entry)
            assertEquals("demo", installed?.id)
            assertEquals(1, io.downloads)
            assertEquals(PluginInstallPhase.COMPLETE, service.state.value.task?.phase)
        }
    }
}
