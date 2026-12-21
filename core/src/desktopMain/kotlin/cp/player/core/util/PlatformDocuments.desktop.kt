package cp.player.core.util

/**
 * Desktop actual：桌面端没有 SAF 文档树，所有操作返回失败 / 空集合。
 *
 * 桌面端下载目录始终是本地文件系统路径，不会走到这里；
 * 这些空实现只是为了让共享的 [PlatformSupport] 可以安全地按 `content://` 前缀分派。
 */
actual object PlatformDocuments {
    actual fun isTreeUri(uri: String): Boolean = false
    actual fun hasPersistedAccess(uri: String): Boolean = false
    actual fun displayName(uri: String): String? = null
    actual fun listChildNames(treeUri: String): List<String> = emptyList()
    actual fun createDocument(treeUri: String, displayName: String, mimeType: String): String? = null
    actual fun findChild(treeUri: String, displayName: String): String? = null
    actual fun findSibling(documentUri: String, displayName: String): String? = null
    actual fun createSibling(documentUri: String, displayName: String, mimeType: String): String? = null
    actual fun exists(uri: String): Boolean = false
    actual fun size(uri: String): Long = 0L
    actual fun lastModified(uri: String): Long = 0L
    actual fun delete(uri: String): Boolean = false
    actual fun readText(uri: String): String? = null
    actual fun readBytes(uri: String): ByteArray? = null
    actual fun writeText(uri: String, content: String): Boolean = false
    actual fun writeBytes(uri: String, bytes: ByteArray): Boolean = false
    actual fun copyFromFile(uri: String, sourcePath: String): Boolean = false
    actual fun copyToFile(uri: String, targetPath: String): Boolean = false
}
