package cp.player.core.backup

import cp.player.core.util.PlatformDispatchers
import cp.player.core.util.PlatformSupport
import cp.player.core.util.currentTimeMillis
import cp.player.core.util.localDateTimeOf
import kotlinx.coroutines.withContext

/**
 * WebDAV 备份与恢复业务服务（协调 [WebDavConfigStore]、[WebDavClient] 与 [BackupManager]）。
 */
class WebDavBackupService(
    private val dataDirProvider: () -> String,
    val configStore: WebDavConfigStore = WebDavConfigStore(),
    val backupManager: BackupManager = BackupManager(dataDirProvider = dataDirProvider),
    val client: WebDavClient = WebDavClient(),
    private val nowMsProvider: () -> Long = { currentTimeMillis() },
) {
    /** 测试 WebDAV 连接。 */
    suspend fun testConnection(config: WebDavConfig = configStore.load()): Result<String> =
        withContext(PlatformDispatchers.IO) {
            client.testConnection(config)
        }

    /** 列出云端已有备份。 */
    suspend fun listRemoteBackups(config: WebDavConfig = configStore.load()): Result<List<WebDavRemoteFile>> =
        withContext(PlatformDispatchers.IO) {
            client.listBackups(config)
        }

    /** 立即执行一次 WebDAV 备份并按策略清理旧备份。 */
    suspend fun backupNow(
        config: WebDavConfig = configStore.load(),
        categories: Set<BackupCategory> = config.defaultCategories,
        includeSensitive: Boolean = config.includeSensitive,
        appVersion: String = "",
    ): Result<String> = withContext(PlatformDispatchers.IO) {
        val now = nowMsProvider()
        val fileName = formatBackupFileName(now)
        val tempZip = "${dataDirProvider()}/.webdav-upload-$now.zip"
        try {
            val manifest = backupManager.exportToZip(
                zipPath = tempZip,
                categories = categories,
                includeSensitive = includeSensitive,
                appVersion = appVersion,
            ).getOrThrow()

            client.uploadFile(config, tempZip, fileName).getOrThrow()

            val pruned = if (config.maxBackupsToKeep > 0) {
                client.pruneOldBackups(config, config.maxBackupsToKeep)
            } else 0

            val summary = "已上传 $fileName（设置 ${manifest.settingsKeyCount} 项 / 听歌记录 ${manifest.playRecordCount} 条" +
                if (pruned > 0) "，清理旧备份 $pruned 份）" else "）"
            configStore.updateLastBackup(now, "ok", "")
            Result.success(summary)
        } catch (e: Throwable) {
            val msg = e.message ?: "未知错误"
            configStore.updateLastBackup(now, "error", msg)
            Result.failure(e)
        } finally {
            PlatformSupport.deleteRecursively(tempZip)
        }
    }

    /** 下载云端备份包到本地缓存并解析其预览摘要（调用方恢复或取消后请删除 [BackupArchiveSummary.archivePath]）。 */
    suspend fun downloadAndInspect(
        remoteFile: WebDavRemoteFile,
        config: WebDavConfig = configStore.load(),
    ): Result<BackupArchiveSummary> = withContext(PlatformDispatchers.IO) {
        val tempZip = "${dataDirProvider()}/.webdav-download-${nowMsProvider()}.zip"
        try {
            client.downloadFile(config, remoteFile.name, tempZip).getOrThrow()
            val summary = backupManager.inspectBackupZip(tempZip).getOrThrow()
            Result.success(summary)
        } catch (e: Throwable) {
            PlatformSupport.deleteRecursively(tempZip)
            Result.failure(e)
        }
    }

    /** 从云端备份包直接下载并恢复。 */
    suspend fun restoreFromRemote(
        remoteFile: WebDavRemoteFile,
        options: RestoreOptions,
        config: WebDavConfig = configStore.load(),
    ): Result<RestoreResult> = withContext(PlatformDispatchers.IO) {
        val tempZip = "${dataDirProvider()}/.webdav-restore-${nowMsProvider()}.zip"
        try {
            client.downloadFile(config, remoteFile.name, tempZip).getOrThrow()
            val result = backupManager.restoreFromZip(tempZip, options).getOrThrow()
            configStore.updateLastRestore(nowMsProvider())
            Result.success(result)
        } catch (e: Throwable) {
            Result.failure(e)
        } finally {
            PlatformSupport.deleteRecursively(tempZip)
        }
    }

    /** 删除云端备份文件。 */
    suspend fun deleteRemoteBackup(
        remoteFile: WebDavRemoteFile,
        config: WebDavConfig = configStore.load(),
    ): Result<Unit> = withContext(PlatformDispatchers.IO) {
        client.deleteFile(config, remoteFile.name)
    }

    /**
     * 按配置尝试自动备份（非阻塞，距上次备份超过设定间隔才执行）。
     * @return 执行了备份则返回结果，未到时间或未启用返回 null。
     */
    suspend fun maybeRunAutoBackup(appVersion: String = ""): Result<String>? {
        val config = configStore.load()
        if (!config.enabled || !config.autoBackupEnabled || !config.isConfigured) return null
        val intervalMs = config.autoBackupIntervalHours.coerceAtLeast(1) * 3_600_000L
        val elapsed = nowMsProvider() - config.lastBackupAtMs
        if (config.lastBackupAtMs > 0L && elapsed < intervalMs) return null
        return backupNow(config = config, appVersion = appVersion)
    }

    companion object {
        fun formatBackupFileName(epochMillis: Long): String {
            val dt = localDateTimeOf(epochMillis)
            fun pad(n: Int): String = if (n < 10) "0$n" else n.toString()
            return "cpplayer-backup-${dt.year}${pad(dt.month)}${pad(dt.day)}-${pad(dt.hour)}${pad(dt.minute)}${pad(dt.second)}.zip"
        }
    }
}
