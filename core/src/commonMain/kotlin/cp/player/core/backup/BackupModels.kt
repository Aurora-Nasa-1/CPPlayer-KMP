package cp.player.core.backup

import kotlinx.serialization.Serializable

/**
 * 备份分类（导出与恢复时均可按分类勾选）。
 */
@Serializable
enum class BackupCategory {
    /** 软件设置（外观、播放、音效、渲染、桌面浮窗/组件、下载目录/缓存上限、更新策略、音源自定义配置等）。 */
    APP_SETTINGS,

    /** 听歌记录（`insights/plays-*.jsonl` 与元数据缓存）。 */
    PLAYING_RECORDS,

    /** 最近播放、搜索历史、播放会话/队列。 */
    HISTORY_AND_SEARCH,

    /** 歌词偏移、歌词源配置、AI 设置与歌曲画像。 */
    LYRICS_AND_AI,

    /** 下载任务记录（`downloads.json`，不含音频文件本体）。 */
    DOWNLOAD_RECORDS,

    /** Scrobble 上报配置与待发送队列。 */
    SCROBBLE_DATA,

    /**
     * 敏感凭据（默认不勾选）：API Key、WebDAV 密码、Last.fm Session、
     * 账号 Cookie/Token、VIP 授权信息等。
     */
    SENSITIVE_DATA,
    ;

    companion object {
        /** 默认导出/备份分类（安全默认值：排除 [SENSITIVE_DATA]）。 */
        val DEFAULT_SELECTION: Set<BackupCategory> = setOf(
            APP_SETTINGS,
            PLAYING_RECORDS,
            HISTORY_AND_SEARCH,
            LYRICS_AND_AI,
            DOWNLOAD_RECORDS,
            SCROBBLE_DATA,
        )

        /** 全部非敏感分类。 */
        val NON_SENSITIVE: Set<BackupCategory> = DEFAULT_SELECTION
    }
}

/** 恢复模式。 */
@Serializable
enum class RestoreMode {
    /** 合并恢复：保留现有数据，覆盖同名键并去重合并听歌记录。 */
    MERGE,

    /** 覆盖恢复：清空所选分类的现有数据后再写入备份内容。 */
    REPLACE,
}

/** 备份包内单个文件的校验清单。 */
@Serializable
data class BackupFileEntry(
    val path: String,
    val sizeBytes: Long,
    val sha256: String,
    val category: BackupCategory,
)

/** 备份包清单（写入 `manifest.json`）。 */
@Serializable
data class BackupManifest(
    val format: String = FORMAT_ID,
    val schemaVersion: Int = SCHEMA_VERSION,
    val createdAtMs: Long,
    val appVersion: String = "",
    val platform: String = "",
    val categories: List<BackupCategory> = emptyList(),
    val includesSensitive: Boolean = false,
    val settingsNamespaces: List<String> = emptyList(),
    val settingsKeyCount: Int = 0,
    val playRecordCount: Int = 0,
    val downloadRecordCount: Int = 0,
    val hasLyricsSources: Boolean = false,
    val hasSongProfiles: Boolean = false,
    val files: List<BackupFileEntry> = emptyList(),
) {
    companion object {
        const val FORMAT_ID = "cpplayer-backup"
        const val SCHEMA_VERSION = 1
        const val MANIFEST_FILE = "manifest.json"
    }
}

/** 本地或云端备份包预览摘要（用于恢复前向用户展示）。 */
data class BackupArchiveSummary(
    val manifest: BackupManifest,
    val archivePath: String,
    val archiveSizeBytes: Long,
)

/** 恢复选项。 */
data class RestoreOptions(
    val selectedCategories: Set<BackupCategory>,
    val mode: RestoreMode = RestoreMode.MERGE,
    val includeSensitive: Boolean = false,
    val verifyChecksums: Boolean = true,
)

/** 恢复结果汇总。 */
data class RestoreResult(
    val restoredNamespaces: Int = 0,
    val restoredKeys: Int = 0,
    val restoredPlayRecords: Int = 0,
    val skippedPlayRecords: Int = 0,
    val restoredDownloadRecords: Int = 0,
    val restoredFiles: Int = 0,
    val warnings: List<String> = emptyList(),
    val requiresRestart: Boolean = true,
)

/** 轻量 JSON 导入/导出包（用于剪贴板/单文件快速迁移设置与记录）。 */
@Serializable
data class BackupJsonBundle(
    val manifest: BackupManifest,
    val settings: Map<String, Map<String, String>> = emptyMap(),
    val playRecordsJsonl: String? = null,
    val downloadsJson: String? = null,
    val lyricsSourcesJson: String? = null,
    val songProfilesJson: String? = null,
)

/** 当前本地可备份数据概览。 */
data class LocalBackupOverview(
    val namespaceCount: Int = 0,
    val playRecordCount: Int = 0,
    val downloadRecordCount: Int = 0,
    val hasLyricsSources: Boolean = false,
    val hasSongProfiles: Boolean = false,
)
