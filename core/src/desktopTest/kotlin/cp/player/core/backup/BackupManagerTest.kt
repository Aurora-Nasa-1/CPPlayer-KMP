package cp.player.core.backup

import cp.player.core.insights.InsightsStore
import cp.player.core.insights.PlayRecord
import cp.player.core.util.PlatformSupport
import cp.player.core.util.SettingsStorage
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BackupManagerTest {

    private class MemorySettingsStorage : SettingsStorage {
        private val map = LinkedHashMap<String, String>()
        override fun getString(key: String, default: String?): String? = map[key] ?: default
        override fun putString(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
        override fun remove(key: String) { map.remove(key) }
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun clear() { map.clear() }
        override fun getAll(): Map<String, String> = LinkedHashMap(map)
        override fun putAll(entries: Map<String, String>) { map.putAll(entries) }
        override fun replaceAll(entries: Map<String, String>) {
            map.clear()
            map.putAll(entries)
        }
    }

    private fun sampleRecord(id: String, startedAt: Long, mediaId: String = "demo://song/$id") = PlayRecord(
        id = id,
        mediaId = mediaId,
        name = "Song $id",
        artist = "Artist",
        provider = "demo",
        startedAt = startedAt,
        playedMs = 120_000L,
        durationMs = 200_000L,
        completed = true,
    )

    @Test
    fun classifierExcludesSensitiveByDefault() {
        assertTrue(BackupKeyClassifier.isSensitiveEntry("cp_ai_settings", "openai_api_key"))
        assertTrue(BackupKeyClassifier.isSensitiveEntry("cp_webdav_settings", "password_sealed"))
        assertTrue(BackupKeyClassifier.isSensitiveEntry("cp_player_prefs", "account_cookie_demo"))
        assertTrue(BackupKeyClassifier.isSensitiveEntry("vip_license", "license_key"))
        assertFalse(BackupKeyClassifier.isSensitiveEntry("cp_player_prefs", "theme_mode"))
        assertEquals(
            BackupCategory.HISTORY_AND_SEARCH,
            BackupKeyClassifier.classifyEntry("cp_player_prefs", "recent_tracks"),
        )
        assertEquals(
            BackupCategory.APP_SETTINGS,
            BackupKeyClassifier.classifyEntry("provider_config_demo", "preferred_region"),
        )
    }

    @Test
    fun zipExportInspectAndMergeRestoreRoundTrip() {
        val tempRoot = Files.createTempDirectory("cp-backup-test-").toFile()
        try {
            val srcDir = File(tempRoot, "src").apply { mkdirs() }
            val dstDir = File(tempRoot, "dst").apply { mkdirs() }
            val zipPath = File(tempRoot, "backup.zip").absolutePath

            val srcStores = mutableMapOf<String, MemorySettingsStorage>()
            fun srcStorage(ns: String) = srcStores.getOrPut(ns) { MemorySettingsStorage() }

            srcStorage("cp_player_prefs").apply {
                putString("theme_mode", "dark")
                putString("recent_tracks", "[{\"id\":\"1\"}]")
                putString("account_cookie_secret", "super-secret")
            }
            srcStorage("cp_ai_settings").apply {
                putString("model", "gpt-5")
                putString("api_key", "sk-hidden")
            }
            srcStorage("provider_config_custom").putString("quality", "lossless")

            val srcInsights = InsightsStore(InsightsStore.directoryUnder(srcDir.absolutePath))
            assertTrue(srcInsights.append(sampleRecord("1", 1_700_000_000_000L)))
            assertTrue(srcInsights.append(sampleRecord("2", 1_700_000_060_000L)))
            PlatformSupport.writeTextFile(
                File(srcDir, "downloads.json").absolutePath,
                """[{"id":"dl1"}]""",
            )
            PlatformSupport.writeTextFile(
                File(srcDir, "lyrics-sources/sources.json").absolutePath,
                """{"order":["amll","lrclib"]}""",
            )

            val srcManager = BackupManager(
                dataDirProvider = { srcDir.absolutePath },
                storageProvider = ::srcStorage,
                namespaceLister = { srcStores.keys.toList() },
                nowMsProvider = { 1_700_000_100_000L },
                platformNameProvider = { "desktop" },
            )

            // 默认导出（不含敏感数据）
            val manifest = srcManager.exportToZip(
                zipPath = zipPath,
                categories = BackupCategory.DEFAULT_SELECTION,
                includeSensitive = false,
                appVersion = "1.0.0",
            ).getOrThrow()

            assertEquals(BackupManifest.FORMAT_ID, manifest.format)
            assertEquals(2, manifest.playRecordCount)
            assertEquals(1, manifest.downloadRecordCount)
            assertTrue(manifest.hasLyricsSources)
            assertFalse(manifest.includesSensitive)

            // 预览
            val summary = srcManager.inspectBackupZip(zipPath).getOrThrow()
            assertEquals(manifest.settingsKeyCount, summary.manifest.settingsKeyCount)
            assertTrue(summary.archiveSizeBytes > 0L)

            // 恢复到目标（预置一条重复记录和一条独有记录 + 一条敏感键）
            val dstStores = mutableMapOf<String, MemorySettingsStorage>()
            fun dstStorage(ns: String) = dstStores.getOrPut(ns) { MemorySettingsStorage() }
            dstStorage("cp_player_prefs").putString("account_cookie_secret", "keep-me")
            val dstInsights = InsightsStore(InsightsStore.directoryUnder(dstDir.absolutePath))
            assertTrue(dstInsights.append(sampleRecord("1", 1_700_000_000_000L)))
            assertTrue(dstInsights.append(sampleRecord("3", 1_700_000_120_000L)))

            val dstManager = BackupManager(
                dataDirProvider = { dstDir.absolutePath },
                storageProvider = ::dstStorage,
                namespaceLister = { dstStores.keys.toList() },
                nowMsProvider = { 1_700_000_200_000L },
                platformNameProvider = { "desktop" },
            )

            val restored = dstManager.restoreFromZip(
                zipPath = zipPath,
                options = RestoreOptions(
                    selectedCategories = BackupCategory.DEFAULT_SELECTION,
                    mode = RestoreMode.MERGE,
                    includeSensitive = false,
                ),
            ).getOrThrow()

            assertEquals("dark", dstStorage("cp_player_prefs").getString("theme_mode"))
            assertEquals("keep-me", dstStorage("cp_player_prefs").getString("account_cookie_secret"))
            assertEquals("gpt-5", dstStorage("cp_ai_settings").getString("model"))
            assertEquals(null, dstStorage("cp_ai_settings").getString("api_key"))
            assertEquals("lossless", dstStorage("provider_config_custom").getString("quality"))
            assertEquals(1, restored.restoredPlayRecords)
            assertEquals(1, restored.skippedPlayRecords)
            assertEquals(3, dstInsights.loadAll().records.size)
            assertTrue(PlatformSupport.exists(File(dstDir, "lyrics-sources/sources.json").absolutePath))
            assertTrue(PlatformSupport.exists(File(dstDir, "downloads.json").absolutePath))
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun jsonExportAndReplaceRestoreRoundTrip() {
        val tempRoot = Files.createTempDirectory("cp-backup-json-").toFile()
        try {
            val srcStores = mutableMapOf<String, MemorySettingsStorage>()
            fun srcStorage(ns: String) = srcStores.getOrPut(ns) { MemorySettingsStorage() }
            srcStorage("cp_player_prefs").putString("font_scale", "1.1")

            val manager = BackupManager(
                dataDirProvider = { tempRoot.absolutePath },
                storageProvider = ::srcStorage,
                namespaceLister = { srcStores.keys.toList() },
                platformNameProvider = { "desktop" },
            )
            val json = manager.exportToJson(
                categories = setOf(BackupCategory.APP_SETTINGS),
                includeSensitive = false,
                appVersion = "1.0.0",
            )

            srcStorage("cp_player_prefs").putString("font_scale", "0.9")
            srcStorage("cp_player_prefs").putString("extra_setting", "should-be-removed")

            manager.restoreFromJson(
                jsonText = json,
                options = RestoreOptions(
                    selectedCategories = setOf(BackupCategory.APP_SETTINGS),
                    mode = RestoreMode.REPLACE,
                    includeSensitive = false,
                ),
            ).getOrThrow()

            assertEquals("1.1", srcStorage("cp_player_prefs").getString("font_scale"))
            assertEquals(null, srcStorage("cp_player_prefs").getString("extra_setting"))
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
