package cp.player.core.util

/**
 * 平台文档 / 内容 URI 访问抽象。
 *
 * - Android：基于 Storage Access Framework（SAF）与 `ContentResolver`，
 *   支持用户通过目录选择器授权的文档树（`content://.../tree/...`）；
 * - Desktop：没有 SAF，所有操作返回失败 / 空集合。
 *
 * 下载目录既可能是本地文件系统路径，也可能是 Android 上用户自选的 SAF 目录树；
 * 下载产物最终路径统一以「文件绝对路径」或「tree 限定的文档 URI」表示。
 */
expect object PlatformDocuments {
    /** 是否为 SAF 目录树根 URI（用户通过目录选择器选中的文件夹）。 */
    fun isTreeUri(uri: String): Boolean

    /** 该目录树 / 文档是否仍有持久化的读写授权。 */
    fun hasPersistedAccess(uri: String): Boolean

    /**
     * 面向用户展示的名称：
     * - 目录树：可读的相对路径（如 `Download/CPPlayer`，已去掉 `primary:` 前缀）；
     * - 文档 URI：文件名（如 `song.flac`）。
     * 无法解析时返回 null。
     */
    fun displayName(uri: String): String?

    /** 列出目录树根目录下的直属文件名（用于下载同名去重）。 */
    fun listChildNames(treeUri: String): List<String>

    /**
     * 在目录树根目录下创建文档，返回 tree 限定的文档 URI；失败返回 null。
     * @param mimeType 文档 MIME 类型（影响系统文件管理器识别）
     */
    fun createDocument(treeUri: String, displayName: String, mimeType: String): String?

    /** 在目录树根目录下查找指定文件名的已有文档 URI；不存在返回 null。 */
    fun findChild(treeUri: String, displayName: String): String?

    /** 在文档同目录（下载根目录）下查找指定文件名的兄弟文档 URI；不存在返回 null。 */
    fun findSibling(documentUri: String, displayName: String): String?

    /** 在文档同目录下创建兄弟文档（已存在则返回已有 URI）；失败返回 null。 */
    fun createSibling(documentUri: String, displayName: String, mimeType: String): String?

    fun exists(uri: String): Boolean

    fun size(uri: String): Long

    fun lastModified(uri: String): Long

    /** 删除文档；不存在视为成功（与文件路径的 deleteRecursively 语义一致）。 */
    fun delete(uri: String): Boolean

    fun readText(uri: String): String?

    fun readBytes(uri: String): ByteArray?

    fun writeText(uri: String, content: String): Boolean

    fun writeBytes(uri: String, bytes: ByteArray): Boolean

    /** 把本地文件完整写入文档（覆盖截断）；字节数不一致或 IO 失败返回 false。 */
    fun copyFromFile(uri: String, sourcePath: String): Boolean

    /** 把文档完整复制到本地文件路径；失败返回 false。 */
    fun copyToFile(uri: String, targetPath: String): Boolean
}

/** 按扩展名推断 SAF 文档创建 / 写入使用的 MIME 类型。 */
internal fun documentMimeTypeFor(fileName: String): String =
    when (fileName.substringAfterLast('.', "").lowercase()) {
        "mp3" -> "audio/mpeg"
        "flac" -> "audio/flac"
        "m4a" -> "audio/mp4"
        "aac" -> "audio/aac"
        "wav" -> "audio/wav"
        "ogg" -> "audio/ogg"
        "opus" -> "audio/opus"
        "ape" -> "audio/x-ape"
        "wma" -> "audio/x-ms-wma"
        "mp4", "m4v" -> "video/mp4"
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        "mov" -> "video/quicktime"
        "lrc", "ttml", "elrc", "txt" -> "text/plain"
        "json" -> "application/json"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        else -> "application/octet-stream"
    }
