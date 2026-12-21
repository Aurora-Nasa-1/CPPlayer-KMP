package cp.player.app.i18n

/** 备份恢复与 WebDAV 同步页文案契约。 */
interface BackupStrings {
    val screenTitle: String
    val entryTitle: String
    val entrySubtitle: String

    // 概览
    val sectionOverview: String
    val overviewLocalTitle: String
    fun overviewLocalSubtitle(namespaces: Int, plays: Int, downloads: Int): String
    val overviewLastBackupTitle: String
    val overviewNeverBackedUp: String
    fun overviewLastBackupOk(time: String): String
    fun overviewLastBackupFailed(time: String, error: String): String

    // 本地导入导出
    val sectionLocal: String
    val exportZipTitle: String
    val exportZipSubtitle: String
    val importZipTitle: String
    val importZipSubtitle: String
    val exportJsonTitle: String
    val exportJsonSubtitle: String
    val importJsonTitle: String
    val importJsonSubtitle: String
    val localNote: String

    // 分类
    val catAppSettings: String
    val catAppSettingsDesc: String
    val catPlayingRecords: String
    val catPlayingRecordsDesc: String
    val catHistoryAndSearch: String
    val catHistoryAndSearchDesc: String
    val catLyricsAndAi: String
    val catLyricsAndAiDesc: String
    val catDownloadRecords: String
    val catDownloadRecordsDesc: String
    val catScrobbleData: String
    val catScrobbleDataDesc: String
    val catSensitiveData: String
    val catSensitiveDataDesc: String

    // 对话框与恢复模式
    val dialogExportTitle: String
    val dialogRestoreTitle: String
    val dialogConfirmExport: String
    val dialogConfirmRestore: String
    val dialogCancel: String
    val restoreModeLabel: String
    val restoreModeMerge: String
    val restoreModeReplace: String
    val restoreModeReplaceWarn: String
    fun previewMeta(time: String, platform: String, version: String, size: String): String
    fun previewCounts(keys: Int, plays: Int, downloads: Int): String
    val sensitiveWarning: String

    // WebDAV 配置
    val sectionWebDav: String
    val webDavEnabled: String
    val webDavEnabledNote: String
    val webDavServerUrl: String
    val webDavServerUrlHint: String
    val webDavUsername: String
    val webDavPassword: String
    val webDavPasswordHint: String
    val webDavRemoteDir: String
    val webDavTestConnection: String
    val webDavTestConnectionNote: String
    val webDavTesting: String
    val webDavConfigHint: String

    // WebDAV 备份与自动策略
    val sectionWebDavBackup: String
    val webDavBackupNow: String
    val webDavBackupNowNote: String
    val webDavBackingUp: String
    val webDavBrowseRemote: String
    val webDavBrowseRemoteNote: String
    val webDavAutoBackup: String
    val webDavAutoBackupNote: String
    val webDavInterval: String
    val webDavIntervalDaily: String
    val webDavIntervalWeekly: String
    val webDavIntervalMonthly: String
    val webDavKeepCount: String
    val webDavKeepUnlimited: String
    val webDavIncludeSensitive: String
    val webDavIncludeSensitiveNote: String

    // 远程备份列表对话框
    val remoteListTitle: String
    val remoteListLoading: String
    val remoteListEmpty: String
    val remoteListRefresh: String
    val remoteActionRestore: String
    val remoteActionDelete: String
    val remoteDeleteConfirmTitle: String
    fun remoteDeleteConfirmMsg(name: String): String
    val remoteInspecting: String

    // 提示反馈
    fun exportZipSuccess(keys: Int, plays: Int): String
    fun exportZipFailed(reason: String): String
    fun exportJsonSuccess(keys: Int, plays: Int): String
    val exportJsonFailed: String
    fun inspectFailed(reason: String): String
    fun restoreSuccess(keys: Int, plays: Int, skipped: Int, files: Int): String
    val restoreRestartHint: String
    fun restoreFailed(reason: String): String
    fun webDavTestFailed(reason: String): String
    fun webDavBackupFailed(reason: String): String
    fun webDavDeleteSuccess(name: String): String
    fun webDavDeleteFailed(reason: String): String
    val webDavNotConfigured: String
}

object BackupStringsZh : BackupStrings {
    override val screenTitle = "备份与恢复"
    override val entryTitle = "备份与恢复（WebDAV）"
    override val entrySubtitle = "全量导入导出软件设置、听歌与下载记录，支持 WebDAV 云端同步"

    override val sectionOverview = "数据概览"
    override val overviewLocalTitle = "本地可备份数据"
    override fun overviewLocalSubtitle(namespaces: Int, plays: Int, downloads: Int) =
        "$namespaces 个设置空间 · $plays 条听歌记录 · $downloads 条下载记录"
    override val overviewLastBackupTitle = "最近 WebDAV 云端备份"
    override val overviewNeverBackedUp = "尚未进行云端备份"
    override fun overviewLastBackupOk(time: String) = "成功 · $time"
    override fun overviewLastBackupFailed(time: String, error: String) = "失败 ($time)：$error"

    override val sectionLocal = "本地导入与导出"
    override val exportZipTitle = "导出完整备份包 (.zip)"
    override val exportZipSubtitle = "包含设置、听歌记录、歌词源与 AI 配置、下载记录等（含 SHA-256 校验）"
    override val importZipTitle = "从备份包恢复 (.zip)"
    override val importZipSubtitle = "先预览包内内容与时间，再选择合并或覆盖恢复"
    override val exportJsonTitle = "导出轻量 JSON 文件"
    override val exportJsonSubtitle = "纯文本 JSON 格式，便于查看、编辑或跨设备快速迁移"
    override val importJsonTitle = "从 JSON 文件导入"
    override val importJsonSubtitle = "读取导出的 JSON 备份并按所选模式恢复"
    override val localNote = "敏感凭据（API Key、WebDAV 密码、账号 Cookie/Token、授权信息）默认不纳入备份，避免分享时泄露。"

    override val catAppSettings = "软件设置"
    override val catAppSettingsDesc = "外观、播放、音效、渲染、桌面组件、更新策略与音源自定义配置"
    override val catPlayingRecords = "听歌记录"
    override val catPlayingRecordsDesc = "全部播放历史分片（plays-*.jsonl）与曲目元数据缓存"
    override val catHistoryAndSearch = "最近播放与搜索历史"
    override val catHistoryAndSearchDesc = "最近播放列表、搜索记录与播放队列会话"
    override val catLyricsAndAi = "歌词与 AI 配置"
    override val catLyricsAndAiDesc = "歌词偏移、歌词源顺序配置、AI 功能设置与歌曲画像"
    override val catDownloadRecords = "下载记录"
    override val catDownloadRecordsDesc = "下载任务清单（不含音频文件本体）"
    override val catScrobbleData = "Scrobble 上报数据"
    override val catScrobbleDataDesc = "Last.fm / 上报队列设置与待同步记录"
    override val catSensitiveData = "敏感凭据"
    override val catSensitiveDataDesc = "API Key、Last.fm Session、Cookie/Token 与授权信息"

    override val dialogExportTitle = "选择导出内容"
    override val dialogRestoreTitle = "预览与恢复备份"
    override val dialogConfirmExport = "导出"
    override val dialogConfirmRestore = "开始恢复"
    override val dialogCancel = "取消"
    override val restoreModeLabel = "恢复模式"
    override val restoreModeMerge = "合并（推荐）"
    override val restoreModeReplace = "覆盖"
    override val restoreModeReplaceWarn = "覆盖模式会先清空所选分类的现有数据，再写入备份内容。"
    override fun previewMeta(time: String, platform: String, version: String, size: String) =
        "$time · $platform ${version.ifBlank { "" }} · $size".trim()
    override fun previewCounts(keys: Int, plays: Int, downloads: Int) =
        "包含设置 $keys 项 · 听歌记录 $plays 条 · 下载记录 $downloads 条"
    override val sensitiveWarning = "仅在你完全信任备份文件存放位置时勾选。"

    override val sectionWebDav = "WebDAV 服务器配置"
    override val webDavEnabled = "启用 WebDAV 云备份"
    override val webDavEnabledNote = "支持坚果云、Nextcloud、OwnCloud、Alist、群晖等标准 WebDAV 服务"
    override val webDavServerUrl = "服务器地址"
    override val webDavServerUrlHint = "如 https://dav.jianguoyun.com/dav/"
    override val webDavUsername = "用户名 / 账号"
    override val webDavPassword = "密码 / 应用密码"
    override val webDavPasswordHint = "坚果云等请填写专用应用密码，本地加密保存"
    override val webDavRemoteDir = "远程备份目录"
    override val webDavTestConnection = "测试连接"
    override val webDavTestConnectionNote = "验证地址、账号密码与 WebDAV 访问权限"
    override val webDavTesting = "正在测试连接…"
    override val webDavConfigHint = "修改地址、账号或密码后自动加密保存到本机，不会随普通备份泄露。"

    override val sectionWebDavBackup = "云端备份与恢复"
    override val webDavBackupNow = "立即备份到 WebDAV"
    override val webDavBackupNowNote = "生成 ZIP 备份包并上传至远程目录"
    override val webDavBackingUp = "正在打包并上传…"
    override val webDavBrowseRemote = "云端备份列表与恢复"
    override val webDavBrowseRemoteNote = "查看、预览恢复或删除 WebDAV 上的历史备份"
    override val webDavAutoBackup = "启动时自动备份"
    override val webDavAutoBackupNote = "距上次成功备份超过设定间隔时在后台自动上传"
    override val webDavInterval = "自动备份间隔"
    override val webDavIntervalDaily = "每天"
    override val webDavIntervalWeekly = "每周"
    override val webDavIntervalMonthly = "每月"
    override val webDavKeepCount = "保留备份份数"
    override val webDavKeepUnlimited = "不限"
    override val webDavIncludeSensitive = "云备份包含敏感凭据"
    override val webDavIncludeSensitiveNote = "开启后将同时上传 API Key 等敏感信息，请确保网盘私密安全"

    override val remoteListTitle = "WebDAV 云端备份"
    override val remoteListLoading = "正在读取云端备份列表…"
    override val remoteListEmpty = "远程目录下暂无备份文件"
    override val remoteListRefresh = "刷新"
    override val remoteActionRestore = "恢复"
    override val remoteActionDelete = "删除"
    override val remoteDeleteConfirmTitle = "删除云端备份"
    override fun remoteDeleteConfirmMsg(name: String) = "确定从 WebDAV 删除「$name」吗？此操作不可撤销。"
    override val remoteInspecting = "正在下载并校验备份包…"

    override fun exportZipSuccess(keys: Int, plays: Int) =
        "备份已导出（设置 $keys 项 · 听歌记录 $plays 条）"
    override fun exportZipFailed(reason: String) = "导出失败：$reason"
    override fun exportJsonSuccess(keys: Int, plays: Int) =
        "JSON 已导出（设置 $keys 项 · 听歌记录 $plays 条）"
    override val exportJsonFailed = "JSON 导出失败"
    override fun inspectFailed(reason: String) = "读取备份失败：$reason"
    override fun restoreSuccess(keys: Int, plays: Int, skipped: Int, files: Int) =
        "已恢复设置 $keys 项 · 听歌记录 $plays 条（跳过 $skipped 条）· 数据文件 $files 个"
    override val restoreRestartHint = "部分界面或引擎设置需重启应用后完全生效"
    override fun restoreFailed(reason: String) = "恢复失败：$reason"
    override fun webDavTestFailed(reason: String) = "连接失败：$reason"
    override fun webDavBackupFailed(reason: String) = "云备份失败：$reason"
    override fun webDavDeleteSuccess(name: String) = "已删除云端备份：$name"
    override fun webDavDeleteFailed(reason: String) = "删除失败：$reason"
    override val webDavNotConfigured = "请先填写 WebDAV 服务器地址"
}

object BackupStringsEn : BackupStrings {
    override val screenTitle = "Backup & Restore"
    override val entryTitle = "Backup & Restore (WebDAV)"
    override val entrySubtitle = "Export/import all settings and records, with full WebDAV cloud backup"

    override val sectionOverview = "Overview"
    override val overviewLocalTitle = "Local backup data"
    override fun overviewLocalSubtitle(namespaces: Int, plays: Int, downloads: Int) =
        "$namespaces settings stores · $plays play records · $downloads download records"
    override val overviewLastBackupTitle = "Last WebDAV backup"
    override val overviewNeverBackedUp = "Not backed up yet"
    override fun overviewLastBackupOk(time: String) = "Success · $time"
    override fun overviewLastBackupFailed(time: String, error: String) = "Failed ($time): $error"

    override val sectionLocal = "Local Import & Export"
    override val exportZipTitle = "Export full backup (.zip)"
    override val exportZipSubtitle = "Settings, listening history, lyrics/AI configs, download records (SHA-256 verified)"
    override val importZipTitle = "Restore from backup (.zip)"
    override val importZipSubtitle = "Preview archive contents before merging or replacing"
    override val exportJsonTitle = "Export lightweight JSON"
    override val exportJsonSubtitle = "Plain-text JSON for quick inspection or migration"
    override val importJsonTitle = "Import from JSON"
    override val importJsonSubtitle = "Load an exported JSON backup and restore"
    override val localNote = "Sensitive credentials (API keys, WebDAV password, cookies/tokens, license) are excluded by default."

    override val catAppSettings = "App settings"
    override val catAppSettingsDesc = "Appearance, playback, audio effects, rendering, widgets, updates, and provider configs"
    override val catPlayingRecords = "Listening records"
    override val catPlayingRecordsDesc = "All play history shards (plays-*.jsonl) and metadata cache"
    override val catHistoryAndSearch = "Recent & search history"
    override val catHistoryAndSearchDesc = "Recent tracks, search history, and playback queue session"
    override val catLyricsAndAi = "Lyrics & AI"
    override val catLyricsAndAiDesc = "Lyric offsets, lyric source order, AI settings, and song profiles"
    override val catDownloadRecords = "Download records"
    override val catDownloadRecordsDesc = "Download task metadata (excludes audio files)"
    override val catScrobbleData = "Scrobble data"
    override val catScrobbleDataDesc = "Last.fm / scrobble queue settings and pending items"
    override val catSensitiveData = "Sensitive credentials"
    override val catSensitiveDataDesc = "API keys, Last.fm session, cookies/tokens, and license"

    override val dialogExportTitle = "Select data to export"
    override val dialogRestoreTitle = "Preview & restore backup"
    override val dialogConfirmExport = "Export"
    override val dialogConfirmRestore = "Restore"
    override val dialogCancel = "Cancel"
    override val restoreModeLabel = "Restore mode"
    override val restoreModeMerge = "Merge (recommended)"
    override val restoreModeReplace = "Replace"
    override val restoreModeReplaceWarn = "Replace mode clears existing data in selected categories before restoring."
    override fun previewMeta(time: String, platform: String, version: String, size: String) =
        "$time · $platform ${version.ifBlank { "" }} · $size".trim()
    override fun previewCounts(keys: Int, plays: Int, downloads: Int) =
        "$keys setting keys · $plays play records · $downloads download records"
    override val sensitiveWarning = "Enable only when you fully trust where the backup is stored."

    override val sectionWebDav = "WebDAV Server"
    override val webDavEnabled = "Enable WebDAV backup"
    override val webDavEnabledNote = "Works with Nextcloud, OwnCloud, Jianguoyun, Alist, Synology, etc."
    override val webDavServerUrl = "Server URL"
    override val webDavServerUrlHint = "e.g. https://dav.example.com/dav/"
    override val webDavUsername = "Username"
    override val webDavPassword = "Password / App password"
    override val webDavPasswordHint = "Stored encrypted locally"
    override val webDavRemoteDir = "Remote directory"
    override val webDavTestConnection = "Test connection"
    override val webDavTestConnectionNote = "Verify endpoint, credentials, and WebDAV access"
    override val webDavTesting = "Testing connection…"
    override val webDavConfigHint = "Saved locally with encryption and excluded from regular backups."

    override val sectionWebDavBackup = "Cloud Backup & Restore"
    override val webDavBackupNow = "Back up to WebDAV now"
    override val webDavBackupNowNote = "Create a ZIP backup and upload to the remote folder"
    override val webDavBackingUp = "Packaging and uploading…"
    override val webDavBrowseRemote = "Browse cloud backups"
    override val webDavBrowseRemoteNote = "List, preview, restore, or delete remote backups"
    override val webDavAutoBackup = "Auto backup on startup"
    override val webDavAutoBackupNote = "Uploads in background when the interval has elapsed"
    override val webDavInterval = "Auto backup interval"
    override val webDavIntervalDaily = "Daily"
    override val webDavIntervalWeekly = "Weekly"
    override val webDavIntervalMonthly = "Monthly"
    override val webDavKeepCount = "Backups to keep"
    override val webDavKeepUnlimited = "Unlimited"
    override val webDavIncludeSensitive = "Include credentials in cloud backup"
    override val webDavIncludeSensitiveNote = "Uploads API keys and tokens — only enable for private servers"

    override val remoteListTitle = "WebDAV Cloud Backups"
    override val remoteListLoading = "Loading remote backups…"
    override val remoteListEmpty = "No backups found in remote directory"
    override val remoteListRefresh = "Refresh"
    override val remoteActionRestore = "Restore"
    override val remoteActionDelete = "Delete"
    override val remoteDeleteConfirmTitle = "Delete remote backup"
    override fun remoteDeleteConfirmMsg(name: String) = "Delete \"$name\" from WebDAV? This cannot be undone."
    override val remoteInspecting = "Downloading and verifying backup…"

    override fun exportZipSuccess(keys: Int, plays: Int) =
        "Backup exported ($keys settings · $plays play records)"
    override fun exportZipFailed(reason: String) = "Export failed: $reason"
    override fun exportJsonSuccess(keys: Int, plays: Int) =
        "JSON exported ($keys settings · $plays play records)"
    override val exportJsonFailed = "JSON export failed"
    override fun inspectFailed(reason: String) = "Failed to inspect backup: $reason"
    override fun restoreSuccess(keys: Int, plays: Int, skipped: Int, files: Int) =
        "Restored $keys settings · $plays play records ($skipped skipped) · $files files"
    override val restoreRestartHint = "Restart the app for all settings to take full effect"
    override fun restoreFailed(reason: String) = "Restore failed: $reason"
    override fun webDavTestFailed(reason: String) = "Connection failed: $reason"
    override fun webDavBackupFailed(reason: String) = "Cloud backup failed: $reason"
    override fun webDavDeleteSuccess(name: String) = "Deleted remote backup: $name"
    override fun webDavDeleteFailed(reason: String) = "Delete failed: $reason"
    override val webDavNotConfigured = "Please enter a WebDAV server URL first"
}
