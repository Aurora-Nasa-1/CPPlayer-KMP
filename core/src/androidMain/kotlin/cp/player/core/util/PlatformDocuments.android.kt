package cp.player.core.util

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File

/**
 * Android SAF actual：通过 [ContentResolver] 访问用户授权的文档树。
 *
 * 所有写入到 SAF 的下载产物都以 **tree 限定的文档 URI** 形式保存
 * （`content://authority/tree/<treeId>/document/<docId>`），
 * 这样仅凭文件 URI 就能反推出所属目录树，从而定位同目录的伴生文件（.lrc / .jpg / .json）。
 */
actual object PlatformDocuments {

    private val appContext: Context? get() = kmpAndroidAppContext()
    private val resolver: ContentResolver? get() = appContext?.contentResolver

    private fun parse(uri: String): Uri? = runCatching { Uri.parse(uri) }.getOrNull()

    /** 真正的目录树根 URI（picker 返回的 `.../tree/<id>`），区别于 tree 限定的文档 URI。 */
    private fun isTreeRootUri(uri: Uri): Boolean {
        val segments = uri.pathSegments
        return segments.size >= 2 && segments[0] == "tree" &&
            !(segments.size >= 4 && segments[2] == "document")
    }

    /** 从 tree 限定的文档 URI 反推目录树根 URI。 */
    private fun treeUriOf(documentUri: Uri): Uri? = runCatching {
        val segments = documentUri.pathSegments
        val authority = documentUri.authority ?: return null
        if (segments.size >= 4 && segments[0] == "tree" && segments[2] == "document") {
            DocumentsContract.buildTreeDocumentUri(authority, segments[1])
        } else null
    }.getOrNull()

    /** 把 provider 返回的文档 URI 规范化为 tree 限定形式（保留文档 ID，补上 tree 段）。 */
    private fun qualifyWithTree(treeUri: Uri, documentUri: Uri): String? = runCatching {
        val docId = DocumentsContract.getDocumentId(documentUri)
        DocumentsContract.buildDocumentUriUsingTree(treeUri, docId).toString()
    }.getOrNull()

    actual fun isTreeUri(uri: String): Boolean {
        if (!uri.startsWith("content://")) return false
        val parsed = parse(uri) ?: return false
        return isTreeRootUri(parsed)
    }

    actual fun hasPersistedAccess(uri: String): Boolean {
        val ctx = appContext ?: return false
        val parsed = parse(uri) ?: return false
        return runCatching {
            ctx.contentResolver.persistedUriPermissions.any {
                it.uri == parsed && it.isReadPermission && it.isWritePermission
            }
        }.getOrDefault(false)
    }

    actual fun displayName(uri: String): String? {
        val parsed = parse(uri) ?: return null
        if (isTreeRootUri(parsed)) {
            val treeId = runCatching { DocumentsContract.getTreeDocumentId(parsed) }.getOrNull()
                ?: return null
            // ExternalStorageProvider 的目录 ID 形如 `primary:Download/CPPlayer`；
            // 去掉卷前缀只展示用户能认出来的相对路径。
            return treeId.removePrefix("primary:").takeIf { it.isNotBlank() }
        }
        val res = resolver ?: return null
        return runCatching {
            res.query(
                parsed,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }

    actual fun listChildNames(treeUri: String): List<String> {
        val res = resolver ?: return emptyList()
        val tree = parse(treeUri) ?: return emptyList()
        return runCatching {
            val treeId = DocumentsContract.getTreeDocumentId(tree)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, treeId)
            val out = mutableListOf<String>()
            res.query(
                childrenUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    cursor.getString(0)?.let { out += it }
                }
            }
            out
        }.getOrDefault(emptyList())
    }

    actual fun createDocument(treeUri: String, displayName: String, mimeType: String): String? {
        val res = resolver ?: return null
        val tree = parse(treeUri) ?: return null
        if (!isTreeRootUri(tree)) return null
        return runCatching {
            val treeId = DocumentsContract.getTreeDocumentId(tree)
            val parentUri = DocumentsContract.buildDocumentUriUsingTree(tree, treeId)
            val created = DocumentsContract.createDocument(res, parentUri, mimeType, displayName)
                ?: return null
            qualifyWithTree(tree, created)
        }.getOrNull()
    }

    actual fun findChild(treeUri: String, displayName: String): String? {
        val res = resolver ?: return null
        val tree = parse(treeUri) ?: return null
        return runCatching {
            val treeId = DocumentsContract.getTreeDocumentId(tree)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, treeId)
            res.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                ),
                null,
                null,
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val name = cursor.getString(1) ?: continue
                    if (name == displayName) {
                        val docId = cursor.getString(0) ?: continue
                        return DocumentsContract.buildDocumentUriUsingTree(tree, docId).toString()
                    }
                }
                null
            }
        }.getOrNull()
    }

    actual fun findSibling(documentUri: String, displayName: String): String? {
        val doc = parse(documentUri) ?: return null
        val tree = treeUriOf(doc) ?: return null
        return findChild(tree.toString(), displayName)
    }

    actual fun createSibling(documentUri: String, displayName: String, mimeType: String): String? {
        val doc = parse(documentUri) ?: return null
        val tree = treeUriOf(doc) ?: return null
        findChild(tree.toString(), displayName)?.let { return it }
        return createDocument(tree.toString(), displayName, mimeType)
    }

    actual fun exists(uri: String): Boolean {
        val parsed = parse(uri) ?: return false
        if (isTreeRootUri(parsed)) return hasPersistedAccess(uri)
        val res = resolver ?: return false
        return runCatching {
            res.query(
                parsed,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null,
                null,
                null,
            )?.use { it.moveToFirst() } == true
        }.getOrDefault(false)
    }

    actual fun size(uri: String): Long {
        val parsed = parse(uri) ?: return 0L
        val res = resolver ?: return 0L
        return runCatching {
            res.query(
                parsed,
                arrayOf(DocumentsContract.Document.COLUMN_SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else 0L
            } ?: 0L
        }.getOrDefault(0L)
    }

    actual fun lastModified(uri: String): Long {
        val parsed = parse(uri) ?: return 0L
        val res = resolver ?: return 0L
        return runCatching {
            res.query(
                parsed,
                arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else 0L
            } ?: 0L
        }.getOrDefault(0L)
    }

    actual fun delete(uri: String): Boolean {
        val parsed = parse(uri) ?: return false
        if (isTreeRootUri(parsed)) return false
        if (!exists(uri)) return true
        val res = resolver ?: return false
        return runCatching { DocumentsContract.deleteDocument(res, parsed) }.getOrDefault(false)
    }

    actual fun readText(uri: String): String? {
        val parsed = parse(uri) ?: return null
        val res = resolver ?: return null
        return runCatching {
            res.openInputStream(parsed)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        }.getOrNull()
    }

    actual fun readBytes(uri: String): ByteArray? {
        val parsed = parse(uri) ?: return null
        val res = resolver ?: return null
        return runCatching {
            res.openInputStream(parsed)?.use { it.readBytes() }
        }.getOrNull()
    }

    private fun openOutputStream(uri: Uri): java.io.OutputStream? {
        val res = resolver ?: return null
        return runCatching { res.openOutputStream(uri, "wt") }.getOrNull()
            ?: runCatching { res.openOutputStream(uri, "rwt") }.getOrNull()
            ?: runCatching { res.openOutputStream(uri, "w") }.getOrNull()
    }

    actual fun writeText(uri: String, content: String): Boolean {
        val parsed = parse(uri) ?: return false
        return runCatching {
            val out = openOutputStream(parsed) ?: return false
            out.bufferedWriter(Charsets.UTF_8).use { it.write(content) }
            true
        }.getOrDefault(false)
    }

    actual fun writeBytes(uri: String, bytes: ByteArray): Boolean {
        val parsed = parse(uri) ?: return false
        return runCatching {
            val out = openOutputStream(parsed) ?: return false
            out.use { it.write(bytes) }
            true
        }.getOrDefault(false)
    }

    actual fun copyFromFile(uri: String, sourcePath: String): Boolean {
        val parsed = parse(uri) ?: return false
        val source = File(sourcePath)
        if (!source.isFile) return false
        return runCatching {
            val out = openOutputStream(parsed) ?: return false
            val copied = out.use { output ->
                source.inputStream().use { input -> input.copyTo(output) }
            }
            copied == source.length()
        }.getOrDefault(false)
    }

    actual fun copyToFile(uri: String, targetPath: String): Boolean {
        val parsed = parse(uri) ?: return false
        val res = resolver ?: return false
        return runCatching {
            val input = res.openInputStream(parsed) ?: return false
            val target = File(targetPath)
            target.parentFile?.mkdirs()
            input.use { src ->
                target.outputStream().use { out -> src.copyTo(out) }
            }
            true
        }.getOrDefault(false)
    }
}
