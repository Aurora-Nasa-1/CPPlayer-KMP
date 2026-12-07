package cp.player.core.provider

import cp.player.core.pluginrepo.PluginArtifact
import cp.player.core.pluginrepo.PluginCatalogV2
import cp.player.core.pluginrepo.PluginInstallPhase
import cp.player.core.pluginrepo.PluginRepositoryIO
import cp.player.core.pluginrepo.PluginRepositoryService
import cp.player.core.pluginrepo.PluginTarget
import cp.player.core.pluginrepo.RepositoryDescriptorV2
import cp.player.core.pluginrepo.RepositoryPlugin
import cp.player.core.pluginrepo.RepositoryPluginKind
import cp.player.core.pluginrepo.RepositoryPluginV2
import cp.player.core.pluginrepo.RepositoryReleaseV2
import cp.player.core.pluginrepo.PluginArtifactTarget
import cp.player.core.pluginrepo.PluginArtifactV2
import cp.player.core.pluginrepo.PluginInstallOutcome
import cp.player.core.pluginrepo.verifyRepositoryPackage
import cp.player.core.util.SettingsStorage
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModuleManifestIconTest {
    private fun manifest(icon: String?) = ModuleManifest(
        id = "icon-demo",
        name = "Icon Demo",
        version = "1.0.0",
        type = "js",
        entryPoint = "index.js",
        contract = PROVIDER_SDK_CONTRACT,
        icon = icon,
    )

    @Test
    fun `manifest icon accepts relative raster paths https urls and blank`() {
        assertTrue(manifest(null).isLoadable)
        assertTrue(manifest("  ").isLoadable)
        assertNull(manifest("  ").resolvedIcon)
        assertTrue(manifest("icon.png").isLoadable)
        assertTrue(manifest("assets/icon.svg").isLoadable)
        assertTrue(manifest("assets/icon.webp").isLoadable)
        assertTrue(manifest("https://example.com/icon.png").isLoadable)
        assertTrue(manifest("https://example.com/icon.svg").isLoadable)

        assertFalse(manifest("http://example.com/icon.png").isLoadable)
        assertFalse(manifest("data:image/png;base64,AAAA").isLoadable)
        assertFalse(manifest("../icon.png").isLoadable)
        assertFalse(manifest("/icon.png").isLoadable)
        assertFalse(manifest("icon.txt").isLoadable)
    }

    @Test
    fun `provider factory resolves relative and https icons`() {
        val dir = Files.createTempDirectory("provider-icon-").toFile()
        try {
            File(dir, "index.js").writeText("globalThis.provider = { capabilities: [] };")
            val missing = assertNotNull(ProviderFactory.create(manifest("assets/icon.png"), dir.absolutePath))
            assertNull(missing.icon)

            val iconFile = File(dir, "assets/icon.png").apply {
                parentFile.mkdirs()
                writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47))
            }
            val local = assertNotNull(ProviderFactory.create(manifest("assets/icon.png"), dir.absolutePath))
            assertEquals(iconFile.canonicalFile.toURI().toString(), local.icon)

            val validSvg = File(dir, "assets/icon.svg").apply {
                writeText("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64"><circle cx="32" cy="32" r="20"/></svg>""")
            }
            val svgProvider = assertNotNull(ProviderFactory.create(manifest("assets/icon.svg"), dir.absolutePath))
            assertEquals(validSvg.canonicalFile.toURI().toString(), svgProvider.icon)

            File(dir, "assets/unsafe.svg").writeText(
                """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64"><script>alert(1)</script></svg>""",
            )
            val unsafeSvg = assertNotNull(ProviderFactory.create(manifest("assets/unsafe.svg"), dir.absolutePath))
            assertNull(unsafeSvg.icon)

            val remote = assertNotNull(
                ProviderFactory.create(manifest("https://example.com/icon.png"), dir.absolutePath),
            )
            assertEquals("https://example.com/icon.png", remote.icon)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `repository verification enforces declared relative icon in zip`() {
        val dir = Files.createTempDirectory("repo-icon-zip-").toFile()
        try {
            val plugin = RepositoryPlugin(
                id = "icon-demo",
                kind = RepositoryPluginKind.PROVIDER,
                name = "Icon Demo",
                version = "1.0.0",
                artifacts = listOf(PluginArtifact("any", runtime = "js", url = "https://example.com/p.zip")),
            )
            val artifact = plugin.artifacts.single()

            val missingZip = File(dir, "missing.zip")
            ZipOutputStream(missingZip.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("manifest.json"))
                zip.write(Json.encodeToString(manifest("icon.png")).encodeToByteArray())
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("index.js"))
                zip.write("globalThis.provider = {};".encodeToByteArray())
                zip.closeEntry()
            }
            assertFailsWith<IllegalArgumentException> {
                verifyRepositoryPackage(missingZip, plugin, artifact)
            }

            val validZip = File(dir, "valid.zip")
            ZipOutputStream(validZip.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("manifest.json"))
                zip.write(Json.encodeToString(manifest("icon.png")).encodeToByteArray())
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("index.js"))
                zip.write("globalThis.provider = {};".encodeToByteArray())
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("icon.png"))
                zip.write(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47))
                zip.closeEntry()
            }
            verifyRepositoryPackage(validZip, plugin, artifact)

            val unsafeSvgZip = File(dir, "unsafe-svg.zip")
            ZipOutputStream(unsafeSvgZip.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("manifest.json"))
                zip.write(Json.encodeToString(manifest("icon.svg")).encodeToByteArray())
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("index.js"))
                zip.write("globalThis.provider = {};".encodeToByteArray())
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("icon.svg"))
                zip.write(
                    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64"><image href="https://evil.test/x.png"/></svg>""".encodeToByteArray(),
                )
                zip.closeEntry()
            }
            assertFailsWith<IllegalArgumentException> {
                verifyRepositoryPackage(unsafeSvgZip, plugin, artifact)
            }

            val validSvgZip = File(dir, "valid-svg.zip")
            ZipOutputStream(validSvgZip.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("manifest.json"))
                zip.write(Json.encodeToString(manifest("icon.svg")).encodeToByteArray())
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("index.js"))
                zip.write("globalThis.provider = {};".encodeToByteArray())
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("icon.svg"))
                zip.write(
                    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64"><circle cx="32" cy="32" r="20"/></svg>""".encodeToByteArray(),
                )
                zip.closeEntry()
            }
            verifyRepositoryPackage(validSvgZip, plugin, artifact)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `v2 catalog preserves icon and reports total bytes from IO`() = runBlocking {
        val sourceUrl = "https://example.com/v2/index.json"
        val catalog = PluginCatalogV2(
            repository = RepositoryDescriptorV2("io.example.catalog", "Example"),
            plugins = listOf(
                RepositoryPluginV2(
                    id = "icon-demo",
                    publisher = "example",
                    kind = "provider",
                    name = "Icon Demo",
                    icon = "https://example.com/icon.png",
                    releases = listOf(
                        RepositoryReleaseV2(
                            version = "1.0.0",
                            artifacts = listOf(
                                PluginArtifactV2(
                                    target = PluginArtifactTarget("any", "any"),
                                    runtime = "js",
                                    url = "https://example.com/icon-demo.zip",
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val settings = object : SettingsStorage {
            val map = mutableMapOf<String, String>()
            override fun getString(key: String, default: String?) = map[key] ?: default
            override fun putString(key: String, value: String?) {
                if (value == null) map.remove(key) else map[key] = value
            }
            override fun remove(key: String) { map.remove(key) }
            override fun contains(key: String) = key in map
            override fun clear() = map.clear()
        }
        var observedTotalDuringDownload = 0L
        lateinit var service: PluginRepositoryService
        val io = object : PluginRepositoryIO {
            override suspend fun fetchCatalog(url: String) = Json.encodeToString(catalog)
            override suspend fun cachedCatalog(url: String): String? = null
            override suspend fun cacheCatalog(url: String, text: String) = Unit
            override suspend fun preparePackage(
                plugin: RepositoryPlugin,
                artifact: PluginArtifact,
                onProgress: (PluginInstallPhase, Long) -> Unit,
            ) = error("unused")
            override suspend fun preparePackageWithTotal(
                plugin: RepositoryPlugin,
                artifact: PluginArtifact,
                onProgress: (PluginInstallPhase, Long, Long?) -> Unit,
            ): String {
                onProgress(PluginInstallPhase.DOWNLOADING, 512L, 2048L)
                observedTotalDuringDownload = service.state.value.task?.totalBytes ?: 0L
                return "demo.zip"
            }
            override suspend fun discardPackage(path: String) = Unit
        }
        service = PluginRepositoryService(
            settings = settings,
            io = io,
            target = PluginTarget("windows", "x64"),
            installedPlugins = { emptyList() },
        ) { _, _ -> PluginInstallOutcome() }
        service.setNetworkEnabled(true)
        service.addSource(sourceUrl)
        service.refresh()

        val entry = service.state.value.entries.single()
        assertEquals("https://example.com/icon.png", entry.plugin.icon)
        service.install(entry)
        assertEquals(2048L, observedTotalDuringDownload)
    }
}
