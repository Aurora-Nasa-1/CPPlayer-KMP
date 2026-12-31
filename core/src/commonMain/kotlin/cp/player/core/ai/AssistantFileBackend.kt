package cp.player.core.ai

/** 外部文件条目元数据。 */
data class AssistantFileEntry(
    val path: String,
    val relativePath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long = 0L,
    val lastModifiedMs: Long = 0L,
)

/** 搜索命中条目。 */
data class AssistantSearchMatch(
    val path: String,
    val relativePath: String,
    val lineNumber: Int,
    val lineText: String,
    val enclosing: String? = null,
)

/** 单个精准编辑块结果。 */
data class AssistantEditResult(
    val path: String,
    val ok: Boolean,
    val addedLines: Int = 0,
    val removedLines: Int = 0,
    val diffPreview: String = "",
    val previousContent: String? = null,
    val message: String = "",
    val created: Boolean = false,
)

/** 工作区瞬时快照（<=250ms 熔断、<=1.5KB）。 */
data class AssistantWorkspaceSnapshot(
    val rootPath: String,
    val label: String,
    val summary: String,
    val agentsMdSnippet: String = "",
    val gitBranch: String = "",
    val modifiedCount: Int = 0,
)

/**
 * 跨平台外部文件与编程工作区后端（Desktop 真实文件系统 + Android 兼容本地路径）。
 */
expect object AssistantFileBackend {
    /** 将路径规范化为真实绝对路径（防 `../` 越界与符号链接逃逸）。 */
    fun canonicalize(path: String): String?

    /** 判断 [candidatePath] 是否位于 [allowedRoot] 内（或两者相同）。 */
    fun isPathWithin(candidatePath: String, allowedRoot: String): Boolean

    fun exists(path: String): Boolean
    fun isDirectory(path: String): Boolean
    fun fileSize(path: String): Long
    fun lineCount(path: String): Int

    /** 读取 UTF-8 文本文件（超 [maxBytes] 时拒读全文避免 OOM）。 */
    fun readText(path: String, maxBytes: Int = 512 * 1024): Result<String>

    /** 写 UTF-8 文本文件（自动创建父目录）。 */
    fun writeText(path: String, content: String): Result<Unit>

    /** 移动或重命名文件/目录（自动创建目标父目录）。 */
    fun movePath(sourcePath: String, targetPath: String): Result<Unit>

    /** 删除文件或目录。 */
    fun deletePath(path: String): Result<Unit>

    /** 列出目录下文件/子目录（默认跳过 .git/build/node_modules 等噪音目录）。 */
    fun walkFiles(root: String, maxDepth: Int = 4, maxFiles: Int = 400, globPattern: String? = null): List<AssistantFileEntry>

    /** 跨文件文本/正则搜索（跳过二进制与噪音目录）。 */
    fun search(
        root: String,
        pattern: String,
        isRegex: Boolean = false,
        caseSensitive: Boolean = false,
        globPattern: String? = null,
        maxResults: Int = 60,
        includeEnclosing: Boolean = true,
    ): List<AssistantSearchMatch>

    /** 生成轻量工作区启动快照（git 状态 + 前 2 层结构 + AGENTS.md 摘录，硬限时 <=250ms）。 */
    fun buildWorkspaceSnapshot(root: String): AssistantWorkspaceSnapshot

    /** 只读 Git 命令（桌面端可用；Android 返回不支持）。 */
    fun runReadOnlyGit(root: String, args: String): Result<String>
}

/** 构造简洁 unified-style diff 与行变更计数。 */
fun buildCompactUnifiedDiff(
    path: String,
    before: String,
    after: String,
    maxLines: Int = 40,
): Triple<Int, Int, String> {
    val a = before.split('\n')
    val b = after.split('\n')
    var prefix = 0
    while (prefix < a.size && prefix < b.size && a[prefix] == b[prefix]) prefix++
    var suffix = 0
    while (suffix < (a.size - prefix) && suffix < (b.size - prefix) && a[a.size - 1 - suffix] == b[b.size - 1 - suffix]) {
        suffix++
    }
    val removed = (a.size - prefix - suffix).coerceAtLeast(0)
    val added = (b.size - prefix - suffix).coerceAtLeast(0)
    val preview = buildString {
        appendLine("--- a/$path")
        appendLine("+++ b/$path")
        val ctxStart = (prefix - 2).coerceAtLeast(0)
        appendLine("@@ -${ctxStart + 1},${removed + (prefix - ctxStart)} +${ctxStart + 1},${added + (prefix - ctxStart)} @@")
        var emitted = 0
        for (i in ctxStart until prefix) {
            if (emitted++ >= maxLines) break
            appendLine(" ${a[i].trimEnd('\r')}")
        }
        for (i in prefix until a.size - suffix) {
            if (emitted++ >= maxLines) break
            appendLine("-${a[i].trimEnd('\r')}")
        }
        for (i in prefix until b.size - suffix) {
            if (emitted++ >= maxLines) break
            appendLine("+${b[i].trimEnd('\r')}")
        }
        val tailEnd = minOf(a.size, a.size - suffix + 2)
        for (i in (a.size - suffix) until tailEnd) {
            if (emitted++ >= maxLines) break
            appendLine(" ${a[i].trimEnd('\r')}")
        }
        if (emitted >= maxLines) appendLine("... (diff preview truncated)")
    }.trimEnd()
    return Triple(added, removed, preview)
}
