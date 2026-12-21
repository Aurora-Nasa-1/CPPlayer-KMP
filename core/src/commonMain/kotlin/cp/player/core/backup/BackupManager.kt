package cp.player.core.backup

import cp.player.core.download.DownloadTaskStore
import cp.player.core.insights.InsightsStore
import cp.player.core.insights.PlayRecord
import cp.player.core.util.PlatformInfo
import cp.player.core.util.PlatformSupport
import cp.player.core.util.SettingsStorage
import cp.player.core.util.currentTimeMillis
import cp.player.core.util.defaultSettingsStorage
import cp.player.core.util.listSettingsNamespaces
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 全量备份 / 导出 / 预览 / 恢复管理器（KMP `commonMain`）。
 *
 * 支持两种形态：
 * 1. **标准 ZIP 备份包**（推荐，也用于 WebDAV 云备份）：
 *    ```
 *    manifest.json
 *    settings/<namespace>.json
 *    insights/plays.jsonl
 *    insights/track-meta-cache.json
 *    downloads.json
 *    lyrics/sources.json
 *    ai-search/song-profiles.json
 *    ```
 *    每个文件在 `manifest.json` 中记录字节数与 SHA-256，恢复前自动校验。
 * 2. **轻量 JSON 备份文本**（适合快速复制/分享/单文件导出导入）。
 */
class BackupManager(
    private val dataDirProvider: () -> String,
    private val storageProvider: (namespace: String) -> SettingsStorage = { defaultSettingsStorage(it) },
    private val namespaceLister: () -> List<String> = { listSettingsNamespaces() },
    private val nowMsProvider: () -> Long = { currentTimeMillis() },
    private val platformNameProvider: () -> String = { if (PlatformInfo.isAndroid) "android" else "desktop" },
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private val compactJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** 枚举当前设备上全部可参与备份的命名空间（去重、排序、过滤缓存）。 */
    fun discoverNamespaces(): List<String> {
        val discovered = LinkedHashSet<String>()
        BackupKeyClassifier.KNOWN_NAMESPACES.forEach { if (!BackupKeyClassifier.isIgnoredNamespace(it)) discovered.add(it) }
        namespaceLister().forEach { if (!BackupKeyClassifier.isIgnoredNamespace(it)) discovered.add(it) }
        return discovered.sorted()
    }

    /** 汇总当前本地可备份数据概览。 */
    fun collectOverview(): LocalBackupOverview {
        val dataDir = dataDirProvider()
        val insightsStore = InsightsStore(InsightsStore.directoryUnder(dataDir))
        val plays = runCatching { insightsStore.loadAll().records.size }.getOrDefault(0)
        val downloadsPath = "$dataDir/${DownloadTaskStore.FILE_NAME}"
        val downloadsCount = runCatching {
            val raw = PlatformSupport.readTextFile(downloadsPath) ?: return@runCatching 0
            compactJson.decodeFromString<List<kotlinx.serialization.json.JsonObject>>(raw).size
        }.getOrDefault(0)
        val lyricsSourcesPath = "$dataDir/lyrics-sources/sources.json"
        val songProfilesPath = "$dataDir/ai-search/song-profiles.json"
        return LocalBackupOverview(
            namespaceCount = discoverNamespaces().size,
            playRecordCount = plays,
            downloadRecordCount = downloadsCount,
            hasLyricsSources = PlatformSupport.exists(lyricsSourcesPath),
            hasSongProfiles = PlatformSupport.exists(songProfilesPath),
        )
    }

    /** 导出轻量 JSON 文本包。 */
    fun exportToJson(
        categories: Set<BackupCategory> = BackupCategory.DEFAULT_SELECTION,
        includeSensitive: Boolean = false,
        appVersion: String = "",
    ): String {
        val bundle = buildBundle(categories, includeSensitive, appVersion)
        return compactJson.encodeToString(bundle)
    }

    /** 从轻量 JSON 文本包恢复。 */
    fun restoreFromJson(
        jsonText: String,
        options: RestoreOptions,
    ): Result<RestoreResult> = runCatching {
        require(jsonText.isNotBlank()) { "备份内容为空" }
        val bundle = compactJson.decodeFromString<BackupJsonBundle>(jsonText)
        validateManifest(bundle.manifest)
        applyBundle(bundle, options)
    }

    /** 导出完整 ZIP 备份包到 [zipPath]。 */
    fun exportToZip(
        zipPath: String,
        categories: Set<BackupCategory> = BackupCategory.DEFAULT_SELECTION,
        includeSensitive: Boolean = false,
        appVersion: String = "",
    ): Result<BackupManifest> = runCatching {
        val dataDir = dataDirProvider()
        val stagingDir = "$dataDir/.backup-staging-${nowMsProvider()}"
        val fileEntries = mutableListOf<BackupFileEntry>()
        val effectiveCategories = if (includeSensitive) {
            categories + BackupCategory.SENSITIVE_DATA
        } else {
            categories - BackupCategory.SENSITIVE_DATA
        }

        try {
            PlatformSupport.deleteRecursively(stagingDir)
            check(PlatformSupport.ensureDir(stagingDir)) { "无法创建临时备份目录" }

            fun writeAndRecord(relPath: String, content: String, category: BackupCategory) {
                val absPath = "$stagingDir/$relPath"
                check(PlatformSupport.writeTextFile(absPath, content)) { "写入备份文件失败: $relPath" }
                val hash = PlatformSupport.sha256Hex(absPath) ?: ""
                fileEntries.add(
                    BackupFileEntry(
                        path = relPath,
                        sizeBytes = PlatformSupport.fileSize(absPath),
                        sha256 = hash,
                        category = category,
                    ),
                )
            }

            // 1. 设置命名空间
            val exportedNamespaces = mutableListOf<String>()
            var totalKeys = 0
            for (ns in discoverNamespaces()) {
                val all = runCatching { storageProvider(ns).getAll() }.getOrDefault(emptyMap())
                val filtered = BackupKeyClassifier.filterEntries(ns, all, effectiveCategories, includeSensitive)
                if (filtered.isEmpty()) continue
                val rel = "settings/${sanitizeFileName(ns)}.json"
                writeAndRecord(rel, json.encodeToString(filtered), BackupCategory.APP_SETTINGS)
                exportedNamespaces.add(ns)
                totalKeys += filtered.size
            }

            // 2. 听歌记录
            var playRecordCount = 0
            if (BackupCategory.PLAYING_RECORDS in effectiveCategories) {
                val insightsStore = InsightsStore(InsightsStore.directoryUnder(dataDir))
                val loaded = insightsStore.loadAll()
                playRecordCount = loaded.records.size
                if (loaded.records.isNotEmpty()) {
                    writeAndRecord("insights/plays.jsonl", insightsStore.exportJsonLines(loaded.records), BackupCategory.PLAYING_RECORDS)
                }
                val metaPath = "${InsightsStore.directoryUnder(dataDir)}/${InsightsStore.META_CACHE_FILE}"
                PlatformSupport.readTextFile(metaPath)?.takeIf { it.isNotBlank() }?.let { metaText ->
                    writeAndRecord("insights/${InsightsStore.META_CACHE_FILE}", metaText, BackupCategory.PLAYING_RECORDS)
                }
            }

            // 3. 下载记录
            var downloadRecordCount = 0
            if (BackupCategory.DOWNLOAD_RECORDS in effectiveCategories) {
                val downloadsPath = "$dataDir/${DownloadTaskStore.FILE_NAME}"
                PlatformSupport.readTextFile(downloadsPath)?.takeIf { it.isNotBlank() }?.let { dlText ->
                    downloadRecordCount = runCatching {
                        compactJson.decodeFromString<List<kotlinx.serialization.json.JsonObject>>(dlText).size
                    }.getOrDefault(0)
                    writeAndRecord(DownloadTaskStore.FILE_NAME, dlText, BackupCategory.DOWNLOAD_RECORDS)
                }
            }

            // 4. 歌词源配置 & AI 歌曲画像
            var hasLyricsSources = false
            var hasSongProfiles = false
            if (BackupCategory.LYRICS_AND_AI in effectiveCategories) {
                val lyricsSourcesPath = "$dataDir/lyrics-sources/sources.json"
                PlatformSupport.readTextFile(lyricsSourcesPath)?.takeIf { it.isNotBlank() }?.let { text ->
                    hasLyricsSources = true
                    writeAndRecord("lyrics-sources/sources.json", text, BackupCategory.LYRICS_AND_AI)
                }
                val songProfilesPath = "$dataDir/ai-search/song-profiles.json"
                PlatformSupport.readTextFile(songProfilesPath)?.takeIf { it.isNotBlank() }?.let { text ->
                    hasSongProfiles = true
                    writeAndRecord("ai-search/song-profiles.json", text, BackupCategory.LYRICS_AND_AI)
                }
            }

            val manifest = BackupManifest(
                format = BackupManifest.FORMAT_ID,
                schemaVersion = BackupManifest.SCHEMA_VERSION,
                createdAtMs = nowMsProvider(),
                appVersion = appVersion,
                platform = platformNameProvider(),
                categories = effectiveCategories.sortedBy { it.ordinal },
                includesSensitive = includeSensitive,
                settingsNamespaces = exportedNamespaces.sorted(),
                settingsKeyCount = totalKeys,
                playRecordCount = playRecordCount,
                downloadRecordCount = downloadRecordCount,
                hasLyricsSources = hasLyricsSources,
                hasSongProfiles = hasSongProfiles,
                files = fileEntries,
            )

            check(
                PlatformSupport.writeTextFile(
                    "$stagingDir/${BackupManifest.MANIFEST_FILE}",
                    json.encodeToString(manifest),
                ),
            ) { "写入 manifest.json 失败" }

            check(PlatformSupport.zipDirTo(stagingDir, zipPath)) { "打包 ZIP 备份文件失败" }
            manifest
        } finally {
            PlatformSupport.deleteRecursively(stagingDir)
        }
    }

    /** 解析并预览本地 ZIP 备份包。 */
    fun inspectBackupZip(zipPath: String): Result<BackupArchiveSummary> = runCatching {
        require(PlatformSupport.exists(zipPath)) { "备份文件不存在" }
        val dataDir = dataDirProvider()
        val tempDir = "$dataDir/.backup-inspect-${nowMsProvider()}"
        try {
            PlatformSupport.deleteRecursively(tempDir)
            check(PlatformSupport.unzipTo(zipPath, tempDir)) { "无法解压备份包（可能已损坏或不是有效的 ZIP）" }
            val manifestText = PlatformSupport.readTextFile("$tempDir/${BackupManifest.MANIFEST_FILE}")
                ?: error("备份包缺少 manifest.json，不是有效的 CPPlayer 备份文件")
            val manifest = compactJson.decodeFromString<BackupManifest>(manifestText)
            validateManifest(manifest)
            BackupArchiveSummary(
                manifest = manifest,
                archivePath = zipPath,
                archiveSizeBytes = PlatformSupport.fileSize(zipPath),
            )
        } finally {
            PlatformSupport.deleteRecursively(tempDir)
        }
    }

    /** 从本地 ZIP 备份包恢复所选分类。 */
    fun restoreFromZip(
        zipPath: String,
        options: RestoreOptions,
    ): Result<RestoreResult> = runCatching {
        require(PlatformSupport.exists(zipPath)) { "备份文件不存在" }
        val dataDir = dataDirProvider()
        val tempDir = "$dataDir/.backup-restore-${nowMsProvider()}"
        val warnings = mutableListOf<String>()

        try {
            PlatformSupport.deleteRecursively(tempDir)
            check(PlatformSupport.unzipTo(zipPath, tempDir)) { "无法解压备份包" }
            val manifestText = PlatformSupport.readTextFile("$tempDir/${BackupManifest.MANIFEST_FILE}")
                ?: error("备份包缺少 manifest.json")
            val manifest = compactJson.decodeFromString<BackupManifest>(manifestText)
            validateManifest(manifest)

            // 校验文件完整性
            if (options.verifyChecksums) {
                for (entry in manifest.files) {
                    if (entry.sha256.isBlank()) continue
                    val target = "$tempDir/${entry.path}"
                    if (!PlatformSupport.exists(target)) {
                        warnings.add("缺少文件: ${entry.path}")
                        continue
                    }
                    val actual = PlatformSupport.sha256Hex(target)
                    if (actual != null && !actual.equals(entry.sha256, ignoreCase = true)) {
                        error("备份文件校验失败（已损坏）: ${entry.path}")
                    }
                }
            }

            // 读取所有设置文件组装成 bundle 统一复用恢复逻辑
            val settingsMap = LinkedHashMap<String, Map<String, String>>()
            val settingsDir = "$tempDir/settings"
            for (ns in manifest.settingsNamespaces) {
                val filePath = "$settingsDir/${sanitizeFileName(ns)}.json"
                val raw = PlatformSupport.readTextFile(filePath) ?: continue
                val map = runCatching { compactJson.decodeFromString<Map<String, String>>(raw) }.getOrNull()
                if (map != null) {
                    settingsMap[ns] = map
                } else {
                    warnings.add("跳过无法解析的设置文件: $ns")
                }
            }

            val playRecordsJsonl = PlatformSupport.readTextFile("$tempDir/insights/plays.jsonl")
            val metaCacheJson = PlatformSupport.readTextFile("$tempDir/insights/${InsightsStore.META_CACHE_FILE}")
            val downloadsJson = PlatformSupport.readTextFile("$tempDir/${DownloadTaskStore.FILE_NAME}")
            val lyricsSourcesJson = PlatformSupport.readTextFile("$tempDir/lyrics-sources/sources.json")
                ?: PlatformSupport.readTextFile("$tempDir/lyrics/sources.json")
            val songProfilesJson = PlatformSupport.readTextFile("$tempDir/ai-search/song-profiles.json")

            val baseResult = applyBundle(
                bundle = BackupJsonBundle(
                    manifest = manifest,
                    settings = settingsMap,
                    playRecordsJsonl = playRecordsJsonl,
                    downloadsJson = downloadsJson,
                    lyricsSourcesJson = lyricsSourcesJson,
                    songProfilesJson = songProfilesJson,
                ),
                options = options,
            )

            // 同步恢复听歌元数据缓存
            var extraFiles = 0
            if (BackupCategory.PLAYING_RECORDS in options.selectedCategories && !metaCacheJson.isNullOrBlank()) {
                val metaPath = "${InsightsStore.directoryUnder(dataDir)}/${InsightsStore.META_CACHE_FILE}"
                if (PlatformSupport.writeTextFile(metaPath, metaCacheJson)) {
                    extraFiles++
                }
            }

            baseResult.copy(
                restoredFiles = baseResult.restoredFiles + extraFiles,
                warnings = warnings + baseResult.warnings,
            )
        } finally {
            PlatformSupport.deleteRecursively(tempDir)
        }
    }

    private fun buildBundle(
        categories: Set<BackupCategory>,
        includeSensitive: Boolean,
        appVersion: String,
    ): BackupJsonBundle {
        val dataDir = dataDirProvider()
        val effectiveCategories = if (includeSensitive) {
            categories + BackupCategory.SENSITIVE_DATA
        } else {
            categories - BackupCategory.SENSITIVE_DATA
        }
        val settingsMap = LinkedHashMap<String, Map<String, String>>()
        var totalKeys = 0
        for (ns in discoverNamespaces()) {
            val all = runCatching { storageProvider(ns).getAll() }.getOrDefault(emptyMap())
            val filtered = BackupKeyClassifier.filterEntries(ns, all, effectiveCategories, includeSensitive)
            if (filtered.isEmpty()) continue
            settingsMap[ns] = filtered
            totalKeys += filtered.size
        }

        val insightsStore = InsightsStore(InsightsStore.directoryUnder(dataDir))
        val playRecordsJsonl: String?
        val playRecordCount: Int
        if (BackupCategory.PLAYING_RECORDS in effectiveCategories) {
            val loaded = insightsStore.loadAll()
            playRecordCount = loaded.records.size
            playRecordsJsonl = if (loaded.records.isNotEmpty()) insightsStore.exportJsonLines(loaded.records) else null
        } else {
            playRecordCount = 0
            playRecordsJsonl = null
        }

        val downloadsJson = if (BackupCategory.DOWNLOAD_RECORDS in effectiveCategories) {
            PlatformSupport.readTextFile("$dataDir/${DownloadTaskStore.FILE_NAME}")?.takeIf { it.isNotBlank() }
        } else null
        val downloadRecordCount = downloadsJson?.let {
            runCatching { compactJson.decodeFromString<List<kotlinx.serialization.json.JsonObject>>(it).size }.getOrDefault(0)
        } ?: 0

        val lyricsSourcesJson = if (BackupCategory.LYRICS_AND_AI in effectiveCategories) {
            PlatformSupport.readTextFile("$dataDir/lyrics-sources/sources.json")?.takeIf { it.isNotBlank() }
        } else null
        val songProfilesJson = if (BackupCategory.LYRICS_AND_AI in effectiveCategories) {
            PlatformSupport.readTextFile("$dataDir/ai-search/song-profiles.json")?.takeIf { it.isNotBlank() }
        } else null

        val manifest = BackupManifest(
            format = BackupManifest.FORMAT_ID,
            schemaVersion = BackupManifest.SCHEMA_VERSION,
            createdAtMs = nowMsProvider(),
            appVersion = appVersion,
            platform = platformNameProvider(),
            categories = effectiveCategories.sortedBy { it.ordinal },
            includesSensitive = includeSensitive,
            settingsNamespaces = settingsMap.keys.sorted(),
            settingsKeyCount = totalKeys,
            playRecordCount = playRecordCount,
            downloadRecordCount = downloadRecordCount,
            hasLyricsSources = lyricsSourcesJson != null,
            hasSongProfiles = songProfilesJson != null,
        )

        return BackupJsonBundle(
            manifest = manifest,
            settings = settingsMap,
            playRecordsJsonl = playRecordsJsonl,
            downloadsJson = downloadsJson,
            lyricsSourcesJson = lyricsSourcesJson,
            songProfilesJson = songProfilesJson,
        )
    }

    private fun applyBundle(bundle: BackupJsonBundle, options: RestoreOptions): RestoreResult {
        val dataDir = dataDirProvider()
        val effectiveCategories = if (options.includeSensitive) {
            options.selectedCategories + BackupCategory.SENSITIVE_DATA
        } else {
            options.selectedCategories - BackupCategory.SENSITIVE_DATA
        }
        val warnings = mutableListOf<String>()
        var restoredNamespaces = 0
        var restoredKeys = 0
        var restoredPlayRecords = 0
        var skippedPlayRecords = 0
        var restoredDownloadRecords = 0
        var restoredFiles = 0

        // 1. 恢复 SettingsStorage 命名空间
        for ((ns, rawEntries) in bundle.settings) {
            if (BackupKeyClassifier.isIgnoredNamespace(ns)) continue
            val toApply = BackupKeyClassifier.filterEntries(ns, rawEntries, effectiveCategories, options.includeSensitive)
            if (toApply.isEmpty()) continue
            val storage = storageProvider(ns)
            if (options.mode == RestoreMode.REPLACE) {
                // 仅清空当前被选中分类对应的键，避免把未勾选分类（如敏感凭据或历史）误删
                val existing = storage.getAll()
                val kept = LinkedHashMap<String, String>()
                existing.forEach { (k, v) ->
                    val cat = BackupKeyClassifier.classifyEntry(ns, k)
                    if (cat == null || cat !in effectiveCategories) {
                        kept[k] = v
                    }
                }
                kept.putAll(toApply)
                storage.replaceAll(kept)
            } else {
                storage.putAll(toApply)
            }
            restoredNamespaces++
            restoredKeys += toApply.size
        }

        // 2. 恢复听歌记录（MERGE 模式按 (startedAt, mediaId) 去重）
        if (BackupCategory.PLAYING_RECORDS in effectiveCategories && !bundle.playRecordsJsonl.isNullOrBlank()) {
            val insightsStore = InsightsStore(InsightsStore.directoryUnder(dataDir))
            val parsed = insightsStore.parseJsonLines(bundle.playRecordsJsonl)
            skippedPlayRecords = parsed.skippedLines
            if (options.mode == RestoreMode.REPLACE) {
                insightsStore.clear()
                restoredPlayRecords = insightsStore.appendAll(parsed.records)
            } else {
                val existingKeys = insightsStore.loadAll().records.mapTo(HashSet()) { recordDedupKey(it) }
                val toAppend = parsed.records.filter { existingKeys.add(recordDedupKey(it)) }
                restoredPlayRecords = insightsStore.appendAll(toAppend)
                skippedPlayRecords += (parsed.records.size - toAppend.size)
            }
        }

        // 3. 恢复下载记录
        if (BackupCategory.DOWNLOAD_RECORDS in effectiveCategories && !bundle.downloadsJson.isNullOrBlank()) {
            val downloadsPath = "$dataDir/${DownloadTaskStore.FILE_NAME}"
            val ok = PlatformSupport.writeTextFile(downloadsPath, bundle.downloadsJson)
            if (ok) {
                restoredDownloadRecords = runCatching {
                    compactJson.decodeFromString<List<kotlinx.serialization.json.JsonObject>>(bundle.downloadsJson).size
                }.getOrDefault(0)
                restoredFiles++
            } else {
                warnings.add("下载记录写入失败")
            }
        }

        // 4. 恢复歌词源配置 & AI 歌曲画像
        if (BackupCategory.LYRICS_AND_AI in effectiveCategories) {
            if (!bundle.lyricsSourcesJson.isNullOrBlank()) {
                if (PlatformSupport.writeTextFile("$dataDir/lyrics-sources/sources.json", bundle.lyricsSourcesJson)) {
                    restoredFiles++
                } else {
                    warnings.add("歌词源配置写入失败")
                }
            }
            if (!bundle.songProfilesJson.isNullOrBlank()) {
                if (PlatformSupport.writeTextFile("$dataDir/ai-search/song-profiles.json", bundle.songProfilesJson)) {
                    restoredFiles++
                } else {
                    warnings.add("AI 歌曲画像写入失败")
                }
            }
        }

        return RestoreResult(
            restoredNamespaces = restoredNamespaces,
            restoredKeys = restoredKeys,
            restoredPlayRecords = restoredPlayRecords,
            skippedPlayRecords = skippedPlayRecords,
            restoredDownloadRecords = restoredDownloadRecords,
            restoredFiles = restoredFiles,
            warnings = warnings,
            requiresRestart = restoredNamespaces > 0 || restoredFiles > 0,
        )
    }

    private fun validateManifest(manifest: BackupManifest) {
        require(manifest.format == BackupManifest.FORMAT_ID) {
            "不支持的备份格式: ${manifest.format}"
        }
        require(manifest.schemaVersion <= BackupManifest.SCHEMA_VERSION) {
            "备份版本过新 (v${manifest.schemaVersion})，请先更新应用后再恢复"
        }
    }

    private fun recordDedupKey(record: PlayRecord): String = "${record.startedAt}|${record.mediaId}"

    private fun sanitizeFileName(name: String): String =
        name.replace(Regex("[^A-Za-z0-9._-]"), "_")
}
