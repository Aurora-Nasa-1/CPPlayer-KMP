package cp.player.core.download

import cp.player.core.util.PlatformContext
import cp.player.core.util.PlatformSupport
import cp.player.core.util.SettingsStorage

/**
 * 下载根目录与并发配置。
 *
 * 根目录优先读取 [SettingsStorage] 中的 [KEY_DOWNLOAD_ROOT_DIR]，
 * 未配置时回退平台默认下载目录 [PlatformSupport.defaultDownloadsDir]。
 *
 * [rootDir] 每次读取时动态解析（设置优先、缺省平台目录）：
 * [setRootDir] 修改后新任务立即使用新目录，无需重建实例。
 */
class DownloadConfig(
    private val settings: SettingsStorage,
    private val context: PlatformContext
) {
    /** 下载根目录（自定义优先，缺省平台默认目录）；每次读取动态解析，设置更改后即时生效。 */
    val rootDir: String
        get() = settings.getString(KEY_DOWNLOAD_ROOT_DIR)?.takeIf { it.isNotBlank() }
            ?: PlatformSupport.defaultDownloadsDir(context)

    /** 最大并发下载数 */
    val maxConcurrent: Int = MAX_CONCURRENT

    /**
     * SAF 目录树下载时的临时 `.part` 目录（应用私有数据目录下）。
     *
     * Android 的 SAF 文档只能通过 `ContentResolver` 顺序流式写入，无法像本地文件那样
     * 随机 seek 续传；因此先落到应用私有目录的 `.part`，完成后再整文件拷入目标文档。
     */
    val partDir: String
        get() = PlatformSupport.dataDir(context) + "/download-parts"

    /** 为指定任务生成稳定的 `.part` 临时文件路径（跨进程重启后可继续续传）。 */
    fun partPathFor(taskId: String): String = "$partDir/${stableKey(taskId)}.part"

    /** 更新自定义下载根目录（传 null 清除，恢复平台默认） */
    fun setRootDir(path: String?) {
        settings.putString(KEY_DOWNLOAD_ROOT_DIR, path)
    }

    companion object {
        /** SettingsStorage key：自定义下载根目录 */
        const val KEY_DOWNLOAD_ROOT_DIR = "download_root_dir"

        /** 最大并发下载数 */
        const val MAX_CONCURRENT = 3

        /** 把任意任务 id（含 `://`、`/` 等字符）映射为安全的文件名片段。 */
        private fun stableKey(id: String): String {
            var h1 = -3750763034362895579L // FNV-1a 64-bit offset basis
            var h2 = 5381L
            for (ch in id) {
                h1 = (h1 xor ch.code.toLong()) * 1099511628211L
                h2 = h2 * 33 + ch.code
            }
            return "${h1.toString(16)}_${h2.toString(16)}"
        }
    }
}
