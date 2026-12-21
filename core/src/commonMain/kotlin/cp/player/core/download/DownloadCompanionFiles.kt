package cp.player.core.download

import cp.player.core.util.PlatformDocuments
import cp.player.core.util.PlatformSupport

/**
 * 下载产物及其伴生文件（同名 `.lrc` / `.jpg` / `.png` / `.json`）的路径解析工具。
 *
 * 兼容两种产物位置：
 * - 本地文件系统路径（桌面端 / Android 默认私有目录）：同目录同名拼扩展名；
 * - Android SAF 文档 URI（`content://...`）：通过 [PlatformDocuments] 在目录树根目录下
 *   按文件名查找 / 创建兄弟文档。
 */
object DownloadCompanionFiles {

    fun isContentUri(path: String): Boolean = path.startsWith("content://")

    /** 音频文件名（不含扩展名，仅文件名部分）；无法解析时返回空串。 */
    fun baseFileName(audioPath: String): String {
        val name = if (isContentUri(audioPath)) {
            PlatformDocuments.displayName(audioPath).orEmpty()
        } else {
            audioPath.substringAfterLast('/').substringAfterLast('\\')
        }
        return name.substringBeforeLast('.', name)
    }

    /** 伴生文件名（如 `song.lrc`）；无法解析时返回 null。 */
    fun companionName(audioPath: String, ext: String): String? {
        val base = baseFileName(audioPath).takeIf { it.isNotBlank() } ?: return null
        return "$base.$ext"
    }

    /** 查找已存在的同目录同名伴生文件；不存在返回 null。 */
    fun findExisting(audioPath: String, ext: String): String? {
        if (isContentUri(audioPath)) {
            val name = companionName(audioPath, ext) ?: return null
            return PlatformDocuments.findSibling(audioPath, name)
        }
        val base = audioPath.substringBeforeLast('.', "")
        if (base.isBlank()) return null
        val candidate = "$base.$ext"
        return candidate.takeIf { PlatformSupport.exists(candidate) }
    }

    /** 图片加载器可用的 URI：`content://` 原样返回，本地路径补 `file:///`。 */
    fun toDisplayUri(path: String): String =
        if (isContentUri(path)) path else "file:///$path"

    /** 封面伴生文件（jpg 优先，其次 png），返回可直接展示的 URI；不存在返回 null。 */
    fun findCoverUri(audioPath: String): String? =
        (findExisting(audioPath, "jpg") ?: findExisting(audioPath, "png"))?.let(::toDisplayUri)

    /** 删除全部已存在的伴生文件（不删除音频本身）。 */
    fun deleteAll(audioPath: String) {
        listOf("lrc", "jpg", "png", "json").forEach { ext ->
            findExisting(audioPath, ext)?.let { PlatformSupport.deleteRecursively(it) }
        }
    }
}
