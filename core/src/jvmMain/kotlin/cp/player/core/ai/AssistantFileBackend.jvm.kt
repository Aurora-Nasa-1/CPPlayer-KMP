package cp.player.core.ai

import cp.player.core.util.currentTimeMillis
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

actual object AssistantFileBackend {
    private val ignoredDirs = setOf(
        ".git", ".gradle", ".idea", ".vscode", ".workbuddy",
        "node_modules", "build", "dist", "target", "out",
        "__pycache__", ".next", ".nuxt", ".cache", "artifacts",
    )

    private val binaryExtensions = setOf(
        "png", "jpg", "jpeg", "gif", "webp", "ico", "bmp", "svgz",
        "mp3", "flac", "wav", "m4a", "aac", "ogg", "opus", "dsf", "dff",
        "mp4", "mkv", "mov", "webm", "avi",
        "zip", "tar", "gz", "7z", "rar", "jar", "apk", "aab",
        "dll", "so", "dylib", "exe", "bin", "class", "o", "a", "pdf",
        "ttf", "otf", "woff", "woff2", "db", "sqlite", "iprof",
    )

    actual fun canonicalize(path: String): String? = runCatching {
        val f = File(path.trim())
        if (f.exists()) f.toPath().toRealPath().toString() else f.canonicalPath
    }.getOrNull()

    actual fun isPathWithin(candidatePath: String, allowedRoot: String): Boolean {
        val c = canonicalize(candidatePath) ?: return false
        val r = canonicalize(allowedRoot) ?: return false
        val cFile = File(c).toPath().normalize()
        val rFile = File(r).toPath().normalize()
        return cFile.startsWith(rFile)
    }

    actual fun exists(path: String): Boolean = runCatching { File(path).exists() }.getOrDefault(false)
    actual fun isDirectory(path: String): Boolean = runCatching { File(path).isDirectory }.getOrDefault(false)
    actual fun fileSize(path: String): Long = runCatching { File(path).length() }.getOrDefault(0L)

    actual fun lineCount(path: String): Int = runCatching {
        val f = File(path)
        if (!f.isFile || f.length() > 4 * 1024 * 1024) return@runCatching 0
        f.bufferedReader(Charsets.UTF_8).use { reader ->
            var count = 0
            while (reader.readLine() != null) count++
            count
        }
    }.getOrDefault(0)

    actual fun readText(path: String, maxBytes: Int): Result<String> = runCatching {
        val f = File(path)
        require(f.exists() && f.isFile) { "文件不存在：$path" }
        val ext = f.extension.lowercase()
        require(ext !in binaryExtensions) { "二进制文件不支持按文本读取（${f.name}，${f.length()} 字节）" }
        require(f.length() <= maxBytes) {
            "文件过大（${f.length()} 字节 > 上限 $maxBytes 字节），请用 code_outline / batch_search 先定位范围"
        }
        val bytes = f.readBytes()
        require(bytes.take(512).none { it == 0.toByte() }) { "检测到二进制内容，跳过按文本读取" }
        String(bytes, Charsets.UTF_8)
    }

    actual fun writeText(path: String, content: String): Result<Unit> = runCatching {
        val f = File(path)
        f.parentFile?.mkdirs()
        f.writeText(content, Charsets.UTF_8)
    }

    actual fun movePath(sourcePath: String, targetPath: String): Result<Unit> = runCatching {
        val src = File(sourcePath)
        val dst = File(targetPath)
        require(src.exists()) { "源路径不存在：$sourcePath" }
        dst.parentFile?.mkdirs()
        Files.move(src.toPath(), dst.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
    }

    actual fun deletePath(path: String): Result<Unit> = runCatching {
        val f = File(path)
        require(f.exists()) { "路径不存在：$path" }
        val ok = if (f.isDirectory) f.deleteRecursively() else f.delete()
        require(ok) { "删除失败：$path" }
    }

    actual fun walkFiles(
        root: String,
        maxDepth: Int,
        maxFiles: Int,
        globPattern: String?,
    ): List<AssistantFileEntry> {
        val rootFile = File(root)
        if (!rootFile.exists()) return emptyList()
        if (rootFile.isFile) {
            return listOf(
                AssistantFileEntry(
                    path = rootFile.absolutePath,
                    relativePath = rootFile.name,
                    isDirectory = false,
                    sizeBytes = rootFile.length(),
                    lastModifiedMs = rootFile.lastModified(),
                ),
            )
        }
        val matcher = globPattern?.trim()?.takeIf { it.isNotEmpty() && it != "*" }?.let(::globToRegex)
        val rootPath = rootFile.toPath().normalize()
        val out = ArrayList<AssistantFileEntry>(minOf(maxFiles, 64))

        fun visit(dir: File, depth: Int) {
            if (depth > maxDepth || out.size >= maxFiles) return
            val children = dir.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })) ?: return
            for (child in children) {
                if (out.size >= maxFiles) break
                val name = child.name
                if (child.isDirectory) {
                    if (name in ignoredDirs || Files.isSymbolicLink(child.toPath())) continue
                    val rel = rootPath.relativize(child.toPath().normalize()).toString().replace('\\', '/')
                    if (matcher == null || matcher.matches(name) || matcher.matches(rel)) {
                        if (matcher == null) {
                            out += AssistantFileEntry(child.absolutePath, rel, true, 0L, child.lastModified())
                        }
                    }
                    visit(child, depth + 1)
                } else {
                    val rel = rootPath.relativize(child.toPath().normalize()).toString().replace('\\', '/')
                    if (matcher != null && !matcher.matches(name) && !matcher.matches(rel)) continue
                    out += AssistantFileEntry(child.absolutePath, rel, false, child.length(), child.lastModified())
                }
            }
        }
        visit(rootFile, 1)
        return out
    }

    actual fun search(
        root: String,
        pattern: String,
        isRegex: Boolean,
        caseSensitive: Boolean,
        globPattern: String?,
        maxResults: Int,
        includeEnclosing: Boolean,
    ): List<AssistantSearchMatch> {
        val rootFile = File(root)
        if (!rootFile.exists() || pattern.isEmpty()) return emptyList()
        val regex = runCatching {
            val opts = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
            if (isRegex) Regex(pattern, opts) else Regex(Regex.escape(pattern), opts)
        }.getOrNull() ?: return emptyList()
        val globRegex = globPattern?.trim()?.takeIf { it.isNotEmpty() && it != "*" }?.let(::globToRegex)
        val rootPath = if (rootFile.isDirectory) rootFile.toPath().normalize() else rootFile.parentFile?.toPath()?.normalize()
        val hits = ArrayList<AssistantSearchMatch>()
        val deadlineMs = currentTimeMillis() + 3_000L

        fun scanFile(file: File) {
            if (hits.size >= maxResults || currentTimeMillis() > deadlineMs) return
            val ext = file.extension.lowercase()
            if (ext in binaryExtensions || file.name.endsWith(".min.js") || file.name.endsWith(".min.css") || file.name.endsWith(".map")) return
            if (file.name == "package-lock.json" || file.name == "pnpm-lock.yaml" || file.name == "yarn.lock" || file.name == "Cargo.lock") return
            if (file.length() > 1024 * 1024) return
            val rel = if (rootPath != null) rootPath.relativize(file.toPath().normalize()).toString().replace('\\', '/') else file.name
            if (globRegex != null && !globRegex.matches(file.name) && !globRegex.matches(rel)) return
            val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return
            if (text.take(256).contains('\u0000')) return
            val lines = text.split('\n')
            val symbols by lazy {
                if (includeEnclosing) CodeOutlineExtractor.extractSymbols(rel, text) else emptyList()
            }
            for (idx in lines.indices) {
                if (hits.size >= maxResults) break
                val line = lines[idx]
                if (!regex.containsMatchIn(line)) continue
                val lineNo = idx + 1
                val enc = if (includeEnclosing) {
                    symbols.lastOrNull { lineNo in it.startLine..it.endLine }?.qualifiedName
                } else null
                hits += AssistantSearchMatch(
                    path = file.absolutePath,
                    relativePath = rel,
                    lineNumber = lineNo,
                    lineText = line.trim().take(200),
                    enclosing = enc,
                )
            }
        }

        fun walk(dir: File, depth: Int) {
            if (depth > 8 || hits.size >= maxResults || currentTimeMillis() > deadlineMs) return
            val files = dir.listFiles()?.sortedBy { it.name.lowercase() } ?: return
            for (f in files) {
                if (hits.size >= maxResults || currentTimeMillis() > deadlineMs) break
                if (f.isDirectory) {
                    if (f.name in ignoredDirs || Files.isSymbolicLink(f.toPath())) continue
                    walk(f, depth + 1)
                } else {
                    scanFile(f)
                }
            }
        }

        if (rootFile.isFile) scanFile(rootFile) else walk(rootFile, 1)
        return hits
    }

    actual fun buildWorkspaceSnapshot(root: String): AssistantWorkspaceSnapshot {
        val dir = File(root)
        val label = dir.name.ifBlank { root }
        if (!dir.exists() || !dir.isDirectory) {
            return AssistantWorkspaceSnapshot(rootPath = root, label = label, summary = "目录不可用：$root")
        }
        val deadline = currentTimeMillis() + 250L
        val gitBranch = runQuickGit(dir, listOf("rev-parse", "--abbrev-ref", "HEAD"), 160L).orEmpty().trim()
        val gitStatus = if (currentTimeMillis() < deadline) {
            runQuickGit(dir, listOf("status", "--short"), 160L).orEmpty()
        } else ""
        val modifiedLines = gitStatus.lineSequence().filter { it.isNotBlank() }.toList()

        val manifests = listOf("build.gradle.kts", "settings.gradle.kts", "package.json", "Cargo.toml", "pyproject.toml", "go.mod", "pom.xml")
            .filter { File(dir, it).exists() }

        val topEntries = dir.listFiles()
            ?.filter { it.name !in ignoredDirs }
            ?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
            ?.take(18)
            .orEmpty()
            .joinToString(", ") { if (it.isDirectory) "${it.name}/" else it.name }

        val agentsFile = listOf("AGENTS.md", "CLAUDE.md", ".agents/AGENTS.md")
            .map { File(dir, it) }
            .firstOrNull { it.isFile && it.length() < 64 * 1024 }
        val agentsSnippet = agentsFile?.let {
            runCatching { it.readText(Charsets.UTF_8).trim().take(1_600) }.getOrNull()
        }.orEmpty()

        val summary = buildString {
            append("Workspace: $label ($root)")
            if (gitBranch.isNotEmpty()) {
                append(" | Git: $gitBranch (${modifiedLines.size} modified)")
            }
            if (manifests.isNotEmpty()) append("\nManifests: ${manifests.joinToString(", ")}")
            if (topEntries.isNotEmpty()) append("\nLayout: $topEntries")
            if (agentsFile != null) append("\nRules file: ${agentsFile.name} (injected)")
        }.take(1_500)

        return AssistantWorkspaceSnapshot(
            rootPath = root,
            label = label,
            summary = summary,
            agentsMdSnippet = agentsSnippet,
            gitBranch = gitBranch,
            modifiedCount = modifiedLines.size,
        )
    }

    actual fun runReadOnlyGit(root: String, args: String): Result<String> = runCatching {
        val dir = File(root)
        require(dir.isDirectory) { "目录不存在：$root" }
        val tokens = args.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        require(tokens.isNotEmpty()) { "缺少 git 子命令" }
        val allowed = setOf("status", "diff", "log", "show", "branch", "rev-parse", "ls-files")
        require(tokens.first() in allowed) { "只允许只读 git 子命令（${allowed.joinToString("/")}）" }
        val out = runQuickGit(dir, tokens, 4_000L) ?: error("无法执行 git 或已超时")
        out.ifBlank { "(empty)" }
    }

    private fun runQuickGit(dir: File, args: List<String>, timeoutMs: Long): String? = runCatching {
        val pb = ProcessBuilder(listOf("git") + args).directory(dir).redirectErrorStream(true)
        val proc = pb.start()
        val done = proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        if (!done) {
            proc.destroyForcibly()
            return null
        }
        val text = proc.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        if (proc.exitValue() == 0) text else null
    }.getOrNull()

    private fun globToRegex(glob: String): Regex {
        val sb = StringBuilder("^")
        var i = 0
        while (i < glob.length) {
            when (val c = glob[i]) {
                '*' -> {
                    if (i + 1 < glob.length && glob[i + 1] == '*') {
                        sb.append(".*")
                        i++
                    } else {
                        sb.append("[^/]*")
                    }
                }
                '?' -> sb.append('.')
                '{' -> sb.append('(')
                '}' -> sb.append(')')
                ',' -> sb.append('|')
                '.', '+', '(', ')', '[', ']', '^', '$', '|', '\\' -> sb.append('\\').append(c)
                else -> sb.append(c)
            }
            i++
        }
        sb.append('$')
        return Regex(sb.toString(), RegexOption.IGNORE_CASE)
    }
}
