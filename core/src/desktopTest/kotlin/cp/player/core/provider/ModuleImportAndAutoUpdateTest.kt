package cp.player.core.provider

import cp.player.core.util.PlatformContext
import cp.player.core.util.SettingsStorage
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModuleImportAndAutoUpdateTest {

    private class MapSettings : SettingsStorage {
        private val map = mutableMapOf<String, String>()
        override fun getString(key: String, default: String?): String? = map[key] ?: default
        override fun putString(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
        override fun remove(key: String) { map.remove(key) }
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun clear() { map.clear() }
    }

    private lateinit var tempModulesDir: File
    private lateinit var tempZipDir: File
    private lateinit var moduleManager: ModuleManager
    private lateinit var providerManager: ProviderManager
    private val context = PlatformContext()

    @BeforeTest
    fun setup() {
        tempModulesDir = Files.createTempDirectory("cp_modules_test").toFile()
        tempZipDir = Files.createTempDirectory("cp_zips_test").toFile()
        val settings = MapSettings()
        val cookieStorage = ProviderCookieStorage(settings)
        providerManager = ProviderManager(settings, cookieStorage)
        moduleManager = ModuleManager(tempModulesDir.absolutePath, context)
        moduleManager.init(providerManager)
    }

    @AfterTest
    fun tearDown() {
        moduleManager.getAvailableProviders().forEach { it.close() }
        runBlockingCloseSessions()
        tempModulesDir.deleteRecursively()
        tempZipDir.deleteRecursively()
    }

    private fun runBlockingCloseSessions() = kotlinx.coroutines.runBlocking { providerManager.sdkSessions.close() }

    private fun createZip(fileName: String, manifestContent: String, extraFiles: Map<String, String> = emptyMap()): File {
        val zipFile = File(tempZipDir, fileName)
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(manifestContent.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            for ((path, content) in mapOf("index.js" to "globalThis.provider = {capabilities: []};") + extraFiles) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return zipFile
    }

    @Test
    fun importZipReturnsExactProviderInsteadOfLastInList() {
        // 先导入酷狗
        val kugouZip = createZip(
            "kugou.zip",
            """{"id":"kugou","name":"酷狗音乐","type":"js","entryPoint":"index.js","contract":"kmp-sdk-v1","version":"1.0.0"}"""
        )
        val kugouResult = moduleManager.importModuleDetails(kugouZip.absolutePath)
        assertNotNull(kugouResult)
        assertEquals("kugou", kugouResult.provider.id)
        assertEquals("酷狗音乐", kugouResult.provider.name)

        // 再导入咪咕
        val miguZip = createZip(
            "migu.zip",
            """{"id":"migu","name":"咪咕音乐","type":"js","entryPoint":"index.js","contract":"kmp-sdk-v1","version":"1.0.0"}"""
        )
        val miguResult = moduleManager.importModuleDetails(miguZip.absolutePath)
        assertNotNull(miguResult)
        assertEquals("migu", miguResult.provider.id)
        assertEquals("咪咕音乐", miguResult.provider.name)

        // 再次导入酷狗的新版包（ID不变）
        val kugouV2Zip = createZip(
            "kugou_v2.zip",
            """{"id":"kugou","name":"酷狗音乐","type":"js","entryPoint":"index.js","contract":"kmp-sdk-v1","version":"2.0.0"}"""
        )
        val kugouV2Result = moduleManager.importModuleDetails(kugouV2Zip.absolutePath)
        assertNotNull(kugouV2Result)
        // 关键断言：必须精确返回酷狗，不能返回列表最后的咪咕！
        assertEquals("kugou", kugouV2Result.provider.id)
        assertEquals("酷狗音乐", kugouV2Result.provider.name)
        assertTrue(kugouV2Result.isUpdate)
        assertEquals("kugou", kugouV2Result.replacedProviderId)
    }

    @Test
    fun importRejectsSameNameDifferentIdAndExactUpdateMismatch() {
        // 先导入旧版酷狗，ID 为 kugou-music-rs
        val oldKugouZip = createZip(
            "kugou_old.zip",
            """{"id":"kugou-music-rs","name":"酷狗音乐","type":"js","entryPoint":"index.js","contract":"kmp-sdk-v1","version":"0.1.0"}"""
        )
        val r1 = moduleManager.importModuleDetails(oldKugouZip.absolutePath)
        assertNotNull(r1)
        assertEquals("kugou-music-rs", r1.provider.id)
        assertTrue(File(tempModulesDir, "kugou-music-rs").exists())

        // 用户导入新包，名称同为「酷狗音乐」，但作者将包 ID 改为了 kugou
        val newKugouZip = createZip(
            "kugou_new.zip",
            """{"id":"kugou","name":"酷狗音乐","type":"js","entryPoint":"index.js","contract":"kmp-sdk-v1","version":"0.2.0"}"""
        )
        val r2 = moduleManager.importModuleDetails(newKugouZip.absolutePath)
        assertNull(r2)
        assertNull(moduleManager.updateModuleDetails(newKugouZip.absolutePath, "kugou-music-rs"))
        assertEquals(r1.provider, moduleManager.getProvider("kugou-music-rs"))
        assertFalse(File(tempModulesDir, "kugou").exists())
        assertTrue(File(tempModulesDir, "kugou-music-rs").exists())
    }

    @Test
    fun importPackageWithLegacySha256InManifestSucceedsWithoutMismatch() {
        // 历史 manifest 中包含 sha256 字段的包不再因循环校验失败，而应兼容导入
        val legacyShaZip = createZip(
            "legacy_sha.zip",
            """{"id":"legacy-sha","name":"带SHA音源","type":"js","entryPoint":"index.js","contract":"kmp-sdk-v1","version":"1.0.0","sha256":"ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"}"""
        )
        val result = moduleManager.importModuleDetails(legacyShaZip.absolutePath)
        assertNotNull(result, "包含历史 sha256 字段的包应成功导入，不应因包内自哈希自相矛盾而报错")
        assertEquals("legacy-sha", result.provider.id)
    }

    @Test
    fun stagedSdkUpdateAppliesAfterRestart() {
        // 导入初始版本
        val v1Zip = createZip(
            "test_source_v1.zip",
            """{"id":"test-src","name":"测试音源","type":"js","entryPoint":"index.js","contract":"kmp-sdk-v1","version":"1.0.0"}""",
        )
        val r1 = moduleManager.importModuleDetails(v1Zip.absolutePath)
        assertNotNull(r1)
        assertEquals("1.0.0", r1.provider.version)

        val v2Zip = createZip(
            "test_source_v2.zip",
            """{"id":"test-src","name":"测试音源","type":"js","entryPoint":"index.js","contract":"kmp-sdk-v1","version":"2.0.0"}""",
        )
        assertTrue(moduleManager.queueRepositoryUpdate(v2Zip.absolutePath, "test-src"))
        assertEquals("1.0.0", moduleManager.getProvider("test-src")?.version)

        // 模拟应用重启：重新初始化 ModuleManager
        val newManager = ModuleManager(tempModulesDir.absolutePath, context)
        newManager.init(providerManager)

        assertFalse(newManager.hasPendingRepositoryUpdate("test-src"), "重启后应自动应用并清除暂存记录")
        val updatedProvider = newManager.getProvider("test-src")
        assertNotNull(updatedProvider)
        assertEquals("2.0.0", updatedProvider.version, "重启后音源版本应已成功更新至 2.0.0")
        updatedProvider.close()
    }

    @Test
    fun stagedUpdateOfActiveProviderKeepsItActiveAcrossRestartWithMultipleProviders() {
        val settings = MapSettings()
        val firstManager = ModuleManager(tempModulesDir.absolutePath, context)
        val firstProviderManager = ProviderManager(settings, ProviderCookieStorage(settings))

        val alphaZip = createZip(
            "alpha_v1.zip",
            """{"id":"alpha-src","name":"Alpha音源","type":"js","entryPoint":"index.js","contract":"kmp-sdk-v1","version":"1.0.0"}""",
        )
        val betaZip = createZip(
            "beta_v1.zip",
            """{"id":"beta-src","name":"Beta音源","type":"js","entryPoint":"index.js","contract":"kmp-sdk-v1","version":"1.0.0"}""",
        )
        val alphaResult = assertNotNull(firstManager.importModuleDetails(alphaZip.absolutePath))
        val betaResult = assertNotNull(firstManager.importModuleDetails(betaZip.absolutePath))
        assertTrue(firstProviderManager.switchProvider(betaResult.provider, context, save = true))
        assertEquals("beta-src", firstProviderManager.getLastActiveProviderId())

        // 更新当前活跃的 beta-src（排队等待重启生效）
        val betaV2Zip = createZip(
            "beta_v2.zip",
            """{"id":"beta-src","name":"Beta音源","type":"js","entryPoint":"index.js","contract":"kmp-sdk-v1","version":"2.0.0"}""",
        )
        assertTrue(firstManager.queueRepositoryUpdate(betaV2Zip.absolutePath, "beta-src"))
        firstManager.getAvailableProviders().forEach { it.close() }
        kotlinx.coroutines.runBlocking { firstProviderManager.close() }

        // 模拟应用重启：重新创建 ProviderManager 和 ModuleManager
        val restartedProviderManager = ProviderManager(settings, ProviderCookieStorage(settings))
        val restartedManager = ModuleManager(tempModulesDir.absolutePath, context)
        restartedManager.init(restartedProviderManager)

        try {
            val activeAfterRestart = assertNotNull(restartedProviderManager.currentProvider)
            assertEquals("beta-src", activeAfterRestart.id, "更新当前音源后重启应保持激活原音源，不能切换到其他音源")
            assertEquals("2.0.0", activeAfterRestart.version, "重启后激活的应是更新后的 2.0.0 版本")
            assertEquals("beta-src", restartedProviderManager.getLastActiveProviderId())

            // 等待后台加载其余音源目录完成
            kotlinx.coroutines.runBlocking {
                val deadline = System.currentTimeMillis() + 3_000L
                while (restartedManager.getProvider("alpha-src") == null && System.currentTimeMillis() < deadline) {
                    kotlinx.coroutines.delay(10)
                }
            }
            assertNotNull(restartedManager.getProvider("alpha-src"))
            assertEquals("1.0.0", restartedManager.getProvider("alpha-src")?.version)
        } finally {
            restartedManager.getAvailableProviders().forEach { it.close() }
            kotlinx.coroutines.runBlocking { restartedProviderManager.close() }
        }
    }

    @Test
    fun stagedUpdateOfInactiveProviderAndFailedUpdateOfActiveProviderPreserveActiveSelection() {
        val settings = MapSettings()
        val firstManager = ModuleManager(tempModulesDir.absolutePath, context)
        val firstProviderManager = ProviderManager(settings, ProviderCookieStorage(settings))

        val alphaZip = createZip(
            "alpha_v1.zip",
            """{"id":"alpha-src","name":"Alpha音源","type":"js","entryPoint":"index.js","contract":"kmp-sdk-v1","version":"1.0.0"}""",
        )
        val betaZip = createZip(
            "beta_v1.zip",
            """{"id":"beta-src","name":"Beta音源","type":"js","entryPoint":"index.js","contract":"kmp-sdk-v1","version":"1.0.0"}""",
        )
        assertNotNull(firstManager.importModuleDetails(alphaZip.absolutePath))
        val betaResult = assertNotNull(firstManager.importModuleDetails(betaZip.absolutePath))
        assertTrue(firstProviderManager.switchProvider(betaResult.provider, context, save = true))

        // 更新非活跃的 alpha-src，同时为活跃的 beta-src 排队一个无效更新
        val alphaV2Zip = createZip(
            "alpha_v2.zip",
            """{"id":"alpha-src","name":"Alpha音源","type":"js","entryPoint":"index.js","contract":"kmp-sdk-v1","version":"2.0.0"}""",
        )
        val badBetaZip = createZip(
            "beta_bad.zip",
            """{"id":"beta-src","name":"Beta音源","type":"js","entryPoint":"index.js","contract":"standard","version":"2.0.0"}""",
        )
        assertTrue(firstManager.queueRepositoryUpdate(alphaV2Zip.absolutePath, "alpha-src"))
        assertTrue(firstManager.queueRepositoryUpdate(badBetaZip.absolutePath, "beta-src"))
        firstManager.getAvailableProviders().forEach { it.close() }
        kotlinx.coroutines.runBlocking { firstProviderManager.close() }

        val restartedProviderManager = ProviderManager(settings, ProviderCookieStorage(settings))
        val restartedManager = ModuleManager(tempModulesDir.absolutePath, context)
        restartedManager.init(restartedProviderManager)

        try {
            val activeAfterRestart = assertNotNull(restartedProviderManager.currentProvider)
            assertEquals("beta-src", activeAfterRestart.id, "活跃音源暂存更新失败回滚后，重启仍应激活旧版活跃音源")
            assertEquals("1.0.0", activeAfterRestart.version)
            assertEquals("2.0.0", restartedManager.getProvider("alpha-src")?.version)
        } finally {
            restartedManager.getAvailableProviders().forEach { it.close() }
            kotlinx.coroutines.runBlocking { restartedProviderManager.close() }
        }
    }

    @Test
    fun rejectedPackagesLeaveInstalledScriptAndDescriptorUntouched() {
        val validManifest = """{"id":"test-src","name":"Test","type":"js","entryPoint":"index.js","contract":"kmp-sdk-v1","version":"1.0.0"}"""
        val original = assertNotNull(moduleManager.importModuleDetails(createZip("v1.zip", validManifest).absolutePath))
        val oldScript = File(tempModulesDir, "test-src/index.js").readText()
        listOf(
            validManifest.replace("index.js", "missing.js"),
            validManifest.replace("kmp-sdk-v1", "standard"),
            validManifest.replace("\"test-src\"", "\"../escape\""),
        ).forEachIndexed { index, manifest ->
            assertNull(moduleManager.updateModuleDetails(createZip("bad-$index.zip", manifest).absolutePath, "test-src"))
            assertEquals(original.provider, moduleManager.getProvider("test-src"))
            assertEquals(oldScript, File(tempModulesDir, "test-src/index.js").readText())
        }
        assertFalse(moduleManager.queueRepositoryUpdate(createZip("cross.zip", validManifest).absolutePath, "test-src", "../other"))
    }

    @Test
    fun `deleting a missing module directory also removes its stale descriptor`() {
        val manifest = """{"id":"missing-dir","name":"Missing directory","type":"js","entryPoint":"index.js","contract":"kmp-sdk-v1","version":"1.0.0"}"""
        assertNotNull(moduleManager.importModuleDetails(createZip("missing-dir.zip", manifest).absolutePath))
        assertNotNull(moduleManager.getProvider("missing-dir"))
        assertTrue(File(tempModulesDir, "missing-dir").deleteRecursively())

        // The filesystem deletion already happened, but the manager must still invalidate a
        // descriptor and any startup scan token for this ID.
        assertFalse(moduleManager.deleteModule("missing-dir"))
        assertNull(moduleManager.getProvider("missing-dir"))
        assertTrue(moduleManager.providersFlow.value.none { it.id == "missing-dir" })
    }

    @Test
    fun `legacy cleanup selects only non SDK API v1 and v3 module directories`() {
        fun writeModule(id: String, manifest: String) {
            File(tempModulesDir, id).apply { mkdirs() }
                .resolve("manifest.json").writeText(manifest)
        }
        writeModule("legacy-v1", """{"id":"legacy-v1","name":"Legacy one","type":"js","apiVersion":"v1"}""")
        writeModule("legacy-v3", """{"id":"legacy-v3","name":"Legacy three","type":"http","apiVersion":3,"contract":"old-api"}""")
        writeModule("sdk-v3", """{"id":"sdk-v3","name":"SDK","type":"js","apiVersion":3,"contract":"kmp-sdk-v1"}""")
        writeModule("unrelated-v2", """{"id":"unrelated-v2","name":"Other","type":"js","apiVersion":2}""")

        assertEquals(
            listOf(LegacyProviderModule("legacy-v1", "Legacy one", 1), LegacyProviderModule("legacy-v3", "Legacy three", 3)),
            moduleManager.findLegacyProviderModules(),
        )
        assertFalse(moduleManager.queueLegacyProviderCleanup(setOf("sdk-v3"), "1.8.9"))
        assertTrue(File(tempModulesDir, "sdk-v3").isDirectory)
        assertTrue(moduleManager.queueLegacyProviderCleanup(setOf("legacy-v1", "legacy-v3"), "1.8.9"))
        assertTrue(File(tempModulesDir, "legacy-v1").isDirectory)
        assertTrue(File(tempModulesDir, "legacy-v3").isDirectory)
        assertTrue(File(tempModulesDir, "unrelated-v2").exists())
        assertTrue(File(tempModulesDir, "sdk-v3").exists())
    }

    @Test
    fun `confirmed legacy cleanup waits until target app version starts`() {
        val moduleDirectory = File(tempModulesDir, "legacy-pending").apply { mkdirs() }
        File(moduleDirectory, "manifest.json").writeText(
            """{"id":"legacy-pending","name":"Legacy pending","type":"js","apiVersion":1}""",
        )
        assertTrue(moduleManager.queueLegacyProviderCleanup(setOf("legacy-pending"), "1.8.9"))

        // The update installer can be declined or fail; an old-version restart must leave user files intact.
        moduleManager.init(providerManager, currentVersionName = "1.8.8")
        assertTrue(moduleDirectory.isDirectory)

        // Only after the target version is actually installed and starts may the confirmed directory be removed.
        val updatedManager = ModuleManager(tempModulesDir.absolutePath, context)
        updatedManager.init(providerManager, currentVersionName = "1.8.9")
        assertFalse(moduleDirectory.exists())
        assertFalse(File(tempModulesDir, ".pending-legacy-provider-cleanup.json").exists())
    }
}
