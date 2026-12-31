package cp.player.app.ai.assistant.tools

import cp.player.core.ai.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.*

/** 外部文件与编程工作区宿主回调（隔离目录白名单、撤销记录与指标统计）。 */
internal class AssistantWorkspaceCallbacks(
    val allowedRootsProvider: () -> List<String>,
    val primaryRootProvider: () -> String?,
    val isTrustedCommandPrefix: (prefix: String) -> Boolean,
    val onBlindReadBlocked: () -> Unit,
    val onFileMutated: (path: String, added: Int, removed: Int) -> Unit,
    val onRequestShellApproval: suspend (command: String, cwd: String?, destructive: Boolean) -> Boolean,
    val shellEnabledProvider: () -> Boolean,
)

/**
 * 标准编程 Agent 工具集（按需加载，所有路径均受工作区白名单保护）：
 * - 浏览与定位：`list_dir`、`batch_search`、`code_outline`
 * - 读取：`read_file`、`read_slices`
 * - 写入与编辑：`write_file`、`edit_file`、`apply_edits`
 * - 文件管理：`move_file`、`delete_file`
 * - 命令执行（桌面端）：`run_command`、`run_checks`
 */
internal fun buildWorkspaceCodingTools(cb: AssistantWorkspaceCallbacks): List<RichAgentTool> {
    fun resolveAndCheck(rawPath: String?, allowMissing: Boolean = false): Result<String> {
        val primary = cb.primaryRootProvider()
        val candidate = when {
            rawPath.isNullOrBlank() -> primary ?: return Result.failure(IllegalStateException("尚未挂载外部目录，请让用户在「+ → 附加目录」或设置中添加工作区"))
            rawPath.startsWith("/") || rawPath.matches(Regex("^[A-Za-z]:[\\\\/].*")) -> rawPath
            primary != null -> "$primary/${rawPath.trimStart('/', '\\')}"
            else -> rawPath
        }
        val canon = AssistantFileBackend.canonicalize(candidate)
            ?: return Result.failure(IllegalStateException("无效路径：$rawPath"))
        val roots = cb.allowedRootsProvider()
        val permitted = roots.any { root -> AssistantFileBackend.isPathWithin(canon, root) }
        if (!permitted) {
            return Result.failure(IllegalStateException("路径不在已授权工作区内：$canon"))
        }
        if (!allowMissing && !AssistantFileBackend.exists(canon)) {
            return Result.failure(IllegalStateException("路径不存在：$canon"))
        }
        return Result.success(canon)
    }

    val tools = mutableListOf<RichAgentTool>(
        // list_dir
        assistantTool(
            name = "list_dir",
            description = "列出目录中的文件与子目录（支持深度与 glob 过滤，自动跳过常见构建/依赖目录）。",
            parameters = toolSchema {
                strProp("path", "目录路径（默认工作区根目录）")
                intProp("maxDepth", "最大递归深度（默认 2，最大 6）")
                intProp("maxFiles", "最多返回条目数（默认 120，最大 400）")
                strProp("glob", "可选文件名匹配，如 *.kt")
            },
            category = ToolCategory.FILES,
            riskLevel = ToolRiskLevel.READ,
            displayLabel = "浏览目录",
        ) { args ->
            val resolved = resolveAndCheck(args.strOrNull("path")).getOrElse { return@assistantTool errJson(it.message ?: "无效路径") }
            if (!AssistantFileBackend.isDirectory(resolved)) return@assistantTool errJson("目标不是目录：$resolved")
            val depth = args.int("maxDepth", 2).coerceIn(1, 6)
            val maxFiles = args.int("maxFiles", 120).coerceIn(1, 400)
            val entries = AssistantFileBackend.walkFiles(resolved, maxDepth = depth, maxFiles = maxFiles, globPattern = args.strOrNull("glob"))
            val body = if (entries.isEmpty()) "(empty)" else entries.joinToString("\n") {
                if (it.isDirectory) "${it.relativePath}/" else "${it.relativePath} (${it.sizeBytes}B)"
            }
            AgentToolOutput(content = body, summary = "${entries.size} 项")
        },

        // read_file
        assistantTool(
            name = "read_file",
            description = "读取文本文件内容，可选 startLine/endLine 读取指定行范围。超 800 行且未传范围时返回大纲与提示。",
            parameters = toolSchema(required = listOf("path")) {
                strProp("path", "文件路径")
                intProp("startLine", "起始行（从 1 开始，可选）")
                intProp("endLine", "结束行（含，可选）")
            },
            category = ToolCategory.FILES,
            riskLevel = ToolRiskLevel.READ,
            displayLabel = "读取文件",
        ) { args ->
            val rawPath = args.str("path")
            val resolved = resolveAndCheck(rawPath).getOrElse { return@assistantTool errJson(it.message ?: "无效路径") }
            val text = AssistantFileBackend.readText(resolved, 1024 * 1024).getOrElse { return@assistantTool errJson(it.message ?: "读取失败") }
            val totalLines = text.count { it == '\n' } + 1
            val s = args["startLine"]?.jsonPrimitive?.intOrNull
            val e = args["endLine"]?.jsonPrimitive?.intOrNull
            if (s == null && e == null) {
                if (totalLines > 800) {
                    cb.onBlindReadBlocked()
                    val outline = CodeOutlineExtractor.formatOutline(rawPath, text, maxEntries = 80)
                    return@assistantTool AgentToolOutput(
                        content = "文件共 $totalLines 行（超过 800 行），先返回结构大纲；请传 startLine/endLine 或使用 read_slices 读取所需片段。\n\n$outline",
                        summary = "$rawPath · $totalLines 行（已返回大纲）",
                    )
                }
                AgentToolOutput(
                    content = CodeOutlineExtractor.sliceLines(rawPath, text, 1, totalLines, maxLines = 800),
                    summary = "$rawPath · $totalLines 行",
                )
            } else {
                val startLine = (s ?: 1).coerceAtLeast(1)
                val endLine = (e ?: minOf(totalLines, startLine + 400)).coerceAtLeast(startLine)
                AgentToolOutput(
                    content = CodeOutlineExtractor.sliceLines(rawPath, text, startLine, endLine, maxLines = 600),
                    summary = "$rawPath · L$startLine-$endLine",
                )
            }
        },

        // write_file
        assistantTool(
            name = "write_file",
            description = "创建或覆写单个文本文件（支持 append 追加），写前自动保存快照支持撤销。",
            parameters = toolSchema(required = listOf("path", "content")) {
                strProp("path", "文件路径")
                strProp("content", "要写入的完整文本或追加内容")
                boolProp("overwrite", "文件已存在时是否覆写（默认 true）")
                boolProp("append", "是否追加到文件末尾（默认 false）")
            },
            category = ToolCategory.CODING,
            riskLevel = ToolRiskLevel.MUTATION,
            displayLabel = "写入文件",
        ) { args ->
            val rawPath = args.str("path")
            val content = args["content"]?.jsonPrimitive?.contentOrNull ?: ""
            val overwrite = args.bool("overwrite", true)
            val append = args.bool("append", false)
            val resolved = resolveAndCheck(rawPath, allowMissing = true).getOrElse { return@assistantTool errJson(it.message ?: "无效路径") }
            val existed = AssistantFileBackend.exists(resolved)
            val before = if (existed) AssistantFileBackend.readText(resolved, 2 * 1024 * 1024).getOrNull() else null
            if (existed && !overwrite && !append) {
                return@assistantTool errJson("文件已存在且 overwrite=false：$rawPath")
            }
            val after = if (append && before != null) before + content else content
            val (added, removed, diff) = buildCompactUnifiedDiff(rawPath, before.orEmpty(), after, maxLines = 36)
            val wr = AssistantFileBackend.writeText(resolved, after)
            if (wr.isFailure) return@assistantTool errJson("写入失败：${wr.exceptionOrNull()?.message}")
            cb.onFileMutated(rawPath, added, removed)
            AgentToolOutput(
                content = "${if (existed) "UPDATED" else "CREATED"} $rawPath (+$added -$removed)\n$diff",
                summary = "${if (existed) "更新" else "新建"} $rawPath (+$added -$removed)",
                undoLabel = "撤销写入 $rawPath",
                undoAction = {
                    runCatching {
                        if (before != null) {
                            AssistantFileBackend.writeText(resolved, before)
                            "已恢复 $rawPath"
                        } else {
                            AssistantFileBackend.deletePath(resolved)
                            "已删除新建文件 $rawPath"
                        }
                    }
                },
            )
        },

        // edit_file
        assistantTool(
            name = "edit_file",
            description = "精确替换单个文件中的文本（默认要求 target 唯一匹配），写前自动保存快照支持撤销。",
            parameters = toolSchema(required = listOf("path", "target", "replacement")) {
                strProp("path", "文件路径")
                strProp("target", "原文件中需精确匹配的文本")
                strProp("replacement", "替换后的新文本")
                boolProp("replaceAll", "是否替换全部匹配项（默认 false）")
            },
            category = ToolCategory.CODING,
            riskLevel = ToolRiskLevel.MUTATION,
            displayLabel = "编辑文件",
        ) { args ->
            val rawPath = args.str("path")
            val target = args.str("target")
            val replacement = args["replacement"]?.jsonPrimitive?.contentOrNull ?: ""
            val replaceAll = args.bool("replaceAll", false)
            if (target.isEmpty()) return@assistantTool errJson("target 不能为空")
            val resolved = resolveAndCheck(rawPath).getOrElse { return@assistantTool errJson(it.message ?: "无效路径") }
            val before = AssistantFileBackend.readText(resolved, 2 * 1024 * 1024).getOrElse { return@assistantTool errJson(it.message ?: "无法读取文件") }
            val first = before.indexOf(target)
            if (first < 0) return@assistantTool errJson("未找到匹配的 target，请先用 read_file 确认最新内容")
            if (!replaceAll && before.indexOf(target, first + 1) >= 0) {
                return@assistantTool errJson("target 命中多处，请扩大上下文使其唯一或传 replaceAll=true")
            }
            val after = if (replaceAll) before.replace(target, replacement) else before.replaceRange(first, first + target.length, replacement)
            val (added, removed, diff) = buildCompactUnifiedDiff(rawPath, before, after, maxLines = 36)
            val wr = AssistantFileBackend.writeText(resolved, after)
            if (wr.isFailure) return@assistantTool errJson("写入失败：${wr.exceptionOrNull()?.message}")
            cb.onFileMutated(rawPath, added, removed)
            AgentToolOutput(
                content = "OK $rawPath (+$added -$removed)\n$diff",
                summary = "$rawPath (+$added -$removed)",
                undoLabel = "撤销编辑 $rawPath",
                undoAction = {
                    runCatching {
                        AssistantFileBackend.writeText(resolved, before)
                        "已恢复 $rawPath"
                    }
                },
            )
        },

        // move_file
        assistantTool(
            name = "move_file",
            description = "移动或重命名工作区内的文件或目录。",
            parameters = toolSchema(required = listOf("source", "target")) {
                strProp("source", "源路径")
                strProp("target", "目标路径")
            },
            category = ToolCategory.CODING,
            riskLevel = ToolRiskLevel.MUTATION,
            displayLabel = "移动/重命名",
        ) { args ->
            val srcRaw = args.str("source")
            val dstRaw = args.str("target")
            val src = resolveAndCheck(srcRaw).getOrElse { return@assistantTool errJson(it.message ?: "源路径无效") }
            val dst = resolveAndCheck(dstRaw, allowMissing = true).getOrElse { return@assistantTool errJson(it.message ?: "目标路径无效") }
            val res = AssistantFileBackend.movePath(src, dst)
            if (res.isFailure) return@assistantTool errJson("移动失败：${res.exceptionOrNull()?.message}")
            AgentToolOutput(
                content = "MOVED $srcRaw -> $dstRaw",
                summary = "$srcRaw → $dstRaw",
                undoLabel = "移回 $srcRaw",
                undoAction = {
                    runCatching {
                        AssistantFileBackend.movePath(dst, src)
                        "已移回 $srcRaw"
                    }
                },
            )
        },

        // delete_file
        assistantTool(
            name = "delete_file",
            description = "删除工作区内的指定文件或目录（强制确认）。",
            parameters = toolSchema(required = listOf("path")) {
                strProp("path", "要删除的文件或目录路径")
            },
            category = ToolCategory.CODING,
            riskLevel = ToolRiskLevel.DESTRUCTIVE,
            displayLabel = "删除文件",
        ) { args ->
            val rawPath = args.str("path")
            val resolved = resolveAndCheck(rawPath).getOrElse { return@assistantTool errJson(it.message ?: "无效路径") }
            val wasFile = !AssistantFileBackend.isDirectory(resolved)
            val backup = if (wasFile && AssistantFileBackend.fileSize(resolved) <= 2 * 1024 * 1024) {
                AssistantFileBackend.readText(resolved, 2 * 1024 * 1024).getOrNull()
            } else null
            val res = AssistantFileBackend.deletePath(resolved)
            if (res.isFailure) return@assistantTool errJson("删除失败：${res.exceptionOrNull()?.message}")
            AgentToolOutput(
                content = "DELETED $rawPath",
                summary = "已删除 $rawPath",
                undoLabel = if (backup != null) "恢复 $rawPath" else null,
                undoAction = if (backup != null) {
                    {
                        runCatching {
                            AssistantFileBackend.writeText(resolved, backup)
                            "已恢复 $rawPath"
                        }
                    }
                } else null,
            )
        },

        // 1. batch_search
        assistantTool(
            name = "batch_search",
            description = "批量执行多条搜索、文件匹配或只读 git 查询（text/regex/symbol/glob/git）。",
            parameters = toolSchema(required = listOf("queries")) {
                putJsonObject("queries") {
                    put("type", "array")
                    putJsonObject("items") {
                        put("type", "object")
                        putJsonObject("properties") {
                            enumProp("type", "text", "regex", "symbol", "glob", "git")
                            strProp("pattern", "关键词、正则、glob（如 *.kt）或只读 git 参数（如 status --short）")
                            strProp("path", "可选子目录或文件（相对工作区或绝对路径）")
                            strProp("glob", "可选文件过滤，如 *.kt")
                            enumProp("outputMode", "content", "files_with_matches", "count")
                            boolProp("caseSensitive")
                            boolProp("enclosing", "是否附带外层类/函数名（默认 true）")
                            intProp("maxResults", "每条最多结果数（默认 30）")
                        }
                        putJsonArray("required") { add("type"); add("pattern") }
                    }
                }
            },
            category = ToolCategory.CODING,
            riskLevel = ToolRiskLevel.READ,
            displayLabel = "批量检索",
        ) { args ->
            val queries = (args["queries"] as? JsonArray).orEmpty().take(12)
            if (queries.isEmpty()) return@assistantTool errJson("queries 不能为空")
            val sb = StringBuilder()
            var totalHits = 0
            queries.forEachIndexed { idx, el ->
                val q = el as? JsonObject ?: return@forEachIndexed
                val type = q.str("type").lowercase()
                val pattern = q.str("pattern")
                val targetPath = resolveAndCheck(q.strOrNull("path")).getOrElse {
                    sb.appendLine("## Query ${idx + 1} [$type] $pattern\n(error: ${it.message})")
                    return@forEachIndexed
                }
                val glob = q.strOrNull("glob")
                val outMode = q.str("outputMode").ifBlank { "content" }
                val maxRes = q.int("maxResults", 30).coerceIn(1, 100)
                when (type) {
                    "glob" -> {
                        val files = AssistantFileBackend.walkFiles(targetPath, maxDepth = 6, maxFiles = maxRes, globPattern = pattern)
                        totalHits += files.size
                        sb.appendLine("## Query ${idx + 1} [glob] $pattern (${files.size} matches)")
                        files.forEach { sb.appendLine("  ${it.relativePath}${if (it.isDirectory) "/" else ""}") }
                    }
                    "git" -> {
                        val out = AssistantFileBackend.runReadOnlyGit(targetPath, pattern)
                        sb.appendLine("## Query ${idx + 1} [git] $pattern")
                        sb.appendLine(out.getOrElse { "(error: ${it.message})" }.take(2_500))
                    }
                    else -> {
                        val hits = AssistantFileBackend.search(
                            root = targetPath,
                            pattern = pattern,
                            isRegex = type == "regex",
                            caseSensitive = q.bool("caseSensitive", false),
                            globPattern = glob,
                            maxResults = maxRes,
                            includeEnclosing = q.bool("enclosing", true),
                        )
                        totalHits += hits.size
                        sb.appendLine("## Query ${idx + 1} [$type] $pattern (${hits.size} matches)")
                        when (outMode) {
                            "files_with_matches" -> hits.map { it.relativePath }.distinct().forEach { sb.appendLine("  $it") }
                            "count" -> hits.groupingBy { it.relativePath }.eachCount().forEach { (p, c) -> sb.appendLine("  $p: $c") }
                            else -> hits.forEach { h ->
                                val enc = h.enclosing?.let { " [$it]" }.orEmpty()
                                sb.appendLine("  ${h.relativePath}:${h.lineNumber}$enc  ${h.lineText}")
                            }
                        }
                    }
                }
            }
            AgentToolOutput(
                content = sb.toString().trimEnd().ifBlank { "(no matches)" },
                summary = "搜索 ${queries.size} 项 · 命中 $totalHits 处",
            )
        },

        // 2. code_outline
        assistantTool(
            name = "code_outline",
            description = "提取文件或目录的代码大纲（类/函数签名及行号）或文件清单。",
            parameters = toolSchema(required = listOf("paths")) {
                strArrProp("paths", "1~12 个文件或目录路径")
                enumProp("mode", "skeleton", "map")
            },
            category = ToolCategory.CODING,
            riskLevel = ToolRiskLevel.READ,
            displayLabel = "提取代码骨架",
        ) { args ->
            val paths = args.strList("paths").take(12)
            val mode = args.str("mode").ifBlank { "skeleton" }
            if (paths.isEmpty()) return@assistantTool errJson("paths 不能为空")
            val sb = StringBuilder()
            var fileCount = 0
            for (raw in paths) {
                val resolved = resolveAndCheck(raw).getOrElse {
                    sb.appendLine("## $raw\n(error: ${it.message})")
                    continue
                }
                if (AssistantFileBackend.isDirectory(resolved)) {
                    val entries = AssistantFileBackend.walkFiles(resolved, maxDepth = 4, maxFiles = 60).filter { !it.isDirectory }
                    fileCount += entries.size
                    if (mode == "map") {
                        sb.appendLine("## Map: $raw (${entries.size} files)")
                        entries.forEach { e ->
                            val lines = AssistantFileBackend.lineCount(e.path)
                            sb.appendLine("  ${e.relativePath} (${lines} lines, ${e.sizeBytes}B)")
                        }
                    } else {
                        entries.take(16).forEach { e ->
                            val text = AssistantFileBackend.readText(e.path, 256 * 1024).getOrNull() ?: return@forEach
                            sb.appendLine(CodeOutlineExtractor.formatOutline(e.relativePath, text, maxEntries = 20))
                        }
                        if (entries.size > 16) sb.appendLine("... (+${entries.size - 16} more files)")
                    }
                } else {
                    fileCount++
                    val text = AssistantFileBackend.readText(resolved, 512 * 1024).getOrElse {
                        sb.appendLine("## $raw\n(error: ${it.message})")
                        continue
                    }
                    sb.appendLine(CodeOutlineExtractor.formatOutline(raw, text, maxEntries = 80))
                }
            }
            AgentToolOutput(
                content = sb.toString().trimEnd(),
                summary = "提取骨架 · $fileCount 个文件",
            )
        },

        // 3. read_slices
        assistantTool(
            name = "read_slices",
            description = "按行范围（如 `a.kt:1-120`）或符号名（如 `a.kt::Class.method`）读取代码片段。",
            parameters = toolSchema {
                strArrProp("lineRanges", "如 [\"src/Foo.kt:1-80,140-200\"]；无范围时对 <=800 行读全文，>800 行自动返回骨架")
                strArrProp("symbols", "如 [\"src/Foo.kt::Foo.bar\"] 按符号抗漂移切片")
            },
            category = ToolCategory.FILES,
            riskLevel = ToolRiskLevel.READ,
            displayLabel = "精准读取文件",
        ) { args ->
            val ranges = args.strList("lineRanges").take(12)
            val symbols = args.strList("symbols").take(12)
            if (ranges.isEmpty() && symbols.isEmpty()) {
                return@assistantTool errJson("请提供 lineRanges 或 symbols")
            }
            val sb = StringBuilder()
            var guardedCount = 0

            for (spec in ranges) {
                val (filePart, rangePart) = splitPathAndSpec(spec, ':')
                val resolved = resolveAndCheck(filePart).getOrElse {
                    sb.appendLine("### $filePart\n(error: ${it.message})")
                    continue
                }
                val text = AssistantFileBackend.readText(resolved, 512 * 1024).getOrElse {
                    sb.appendLine("### $filePart\n(error: ${it.message})")
                    continue
                }
                val totalLines = text.count { it == '\n' } + 1
                if (rangePart.isNullOrBlank()) {
                    if (totalLines > 800) {
                        guardedCount++
                        cb.onBlindReadBlocked()
                        sb.appendLine("[Blind-read guard: $filePart has $totalLines lines > 800; returning skeleton instead. Pass lineRanges or symbols to read exact code.]")
                        sb.appendLine(CodeOutlineExtractor.formatOutline(filePart, text, maxEntries = 80))
                    } else {
                        sb.appendLine(CodeOutlineExtractor.sliceLines(filePart, text, 1, totalLines, maxLines = 400))
                    }
                } else {
                    rangePart.split(',').forEach { seg ->
                        val parts = seg.trim().split('-')
                        val s = parts.getOrNull(0)?.toIntOrNull() ?: 1
                        val e = parts.getOrNull(1)?.toIntOrNull() ?: (s + 120)
                        sb.appendLine(CodeOutlineExtractor.sliceLines(filePart, text, s, e, maxLines = 300))
                    }
                }
            }

            for (symSpec in symbols) {
                val idx = symSpec.lastIndexOf("::")
                if (idx <= 0) {
                    sb.appendLine("### $symSpec\n(格式应为 path::SymbolName)")
                    continue
                }
                val filePart = symSpec.substring(0, idx).trim()
                val symName = symSpec.substring(idx + 2).trim()
                val resolved = resolveAndCheck(filePart).getOrElse {
                    sb.appendLine("### $filePart::$symName\n(error: ${it.message})")
                    continue
                }
                if (AssistantFileBackend.isDirectory(resolved)) {
                    val hits = AssistantFileBackend.search(resolved, symName, isRegex = false, maxResults = 5, includeEnclosing = true)
                    if (hits.isEmpty()) {
                        sb.appendLine("### $filePart::$symName (not found)")
                    } else {
                        hits.map { it.path }.distinct().take(3).forEach { p ->
                            val t = AssistantFileBackend.readText(p, 512 * 1024).getOrNull() ?: return@forEach
                            val sliced = CodeOutlineExtractor.sliceSymbol(p, t, symName)
                            if (sliced != null) sb.appendLine(sliced)
                        }
                    }
                } else {
                    val text = AssistantFileBackend.readText(resolved, 512 * 1024).getOrElse {
                        sb.appendLine("### $filePart::$symName\n(error: ${it.message})")
                        continue
                    }
                    val sliced = CodeOutlineExtractor.sliceSymbol(filePart, text, symName)
                    if (sliced != null) {
                        sb.appendLine(sliced)
                    } else {
                        sb.appendLine("### $filePart::$symName (symbol not found; returning outline)")
                        sb.appendLine(CodeOutlineExtractor.formatOutline(filePart, text, maxEntries = 40))
                    }
                }
            }

            val summary = if (guardedCount > 0) {
                "已拦截整文件盲读 ($guardedCount) → 返回骨架"
            } else {
                "已读取 ${ranges.size + symbols.size} 处切片"
            }
            AgentToolOutput(content = sb.toString().trimEnd(), summary = summary)
        },

        // 4. apply_edits
        assistantTool(
            name = "apply_edits",
            description = "批量编辑或创建多个文件，支持预览 diff、撤销与可选 verify 验证命令。",
            parameters = toolSchema(required = listOf("edits")) {
                putJsonObject("edits") {
                    put("type", "array")
                    putJsonObject("items") {
                        put("type", "object")
                        putJsonObject("properties") {
                            strProp("path", "文件路径")
                            strProp("create", "创建或覆写整文件内容（与 hunks 互斥）")
                            boolProp("overwrite")
                            putJsonObject("hunks") {
                                put("type", "array")
                                putJsonObject("items") {
                                    put("type", "object")
                                    putJsonObject("properties") {
                                        strProp("target", "原文件中需精确匹配的唯一文本")
                                        strProp("replacement", "替换后的新文本")
                                        boolProp("replaceAll")
                                    }
                                    putJsonArray("required") { add("target"); add("replacement") }
                                }
                            }
                        }
                        putJsonArray("required") { add("path") }
                    }
                }
                boolProp("dryRun", "仅预览 diff 不落盘")
                strProp("verify", "可选：落盘后立即执行的快验证命令（仅桌面端）")
            },
            category = ToolCategory.CODING,
            riskLevel = ToolRiskLevel.MUTATION,
            displayLabel = "编辑文件",
        ) { args ->
            val edits = (args["edits"] as? JsonArray).orEmpty().take(12)
            val dryRun = args.bool("dryRun", false)
            if (edits.isEmpty()) return@assistantTool errJson("edits 不能为空")

            val undoSnapshots = LinkedHashMap<String, String?>() // path -> previous content (null = newly created)
            val report = StringBuilder()
            var totalAdded = 0
            var totalRemoved = 0
            var okFiles = 0
            var failedFiles = 0

            for (el in edits) {
                val obj = el as? JsonObject ?: continue
                val rawPath = obj.str("path")
                val createContent = obj.strOrNull("create")
                val resolved = resolveAndCheck(rawPath, allowMissing = createContent != null).getOrElse {
                    failedFiles++
                    report.appendLine("FAIL $rawPath: ${it.message}")
                    continue
                }
                val existed = AssistantFileBackend.exists(resolved)
                val before = if (existed) AssistantFileBackend.readText(resolved, 2 * 1024 * 1024).getOrNull() else null
                val after = if (createContent != null) {
                    if (existed && !obj.bool("overwrite", true)) {
                        failedFiles++
                        report.appendLine("FAIL $rawPath: 文件已存在且 overwrite=false")
                        continue
                    }
                    createContent
                } else {
                    val baseText: String = before ?: run {
                        failedFiles++
                        report.appendLine("FAIL $rawPath: 无法读取原文件")
                        continue
                    }
                    val hunks = (obj["hunks"] as? JsonArray).orEmpty()
                    if (hunks.isEmpty()) {
                        failedFiles++
                        report.appendLine("FAIL $rawPath: hunks 为空")
                        continue
                    }
                    var cur: String = baseText
                    var hunkErr: String? = null
                    for ((hi, hel) in hunks.withIndex()) {
                        val h = hel as? JsonObject ?: continue
                        val target = h.str("target")
                        val replacement = h["replacement"]?.jsonPrimitive?.contentOrNull ?: ""
                        val replaceAll = h.bool("replaceAll", false)
                        if (target.isEmpty()) {
                            hunkErr = "hunk[$hi] target 为空"
                            break
                        }
                        val first = cur.indexOf(target)
                        if (first < 0) {
                            hunkErr = "hunk[$hi] 未找到精确匹配内容，请先 read_slices 确认最新文本"
                            break
                        }
                        if (!replaceAll && cur.indexOf(target, first + 1) >= 0) {
                            hunkErr = "hunk[$hi] 命中多处，请扩大 target 上下文使其唯一或传 replaceAll=true"
                            break
                        }
                        cur = if (replaceAll) cur.replace(target, replacement) else cur.replaceRange(first, first + target.length, replacement)
                    }
                    if (hunkErr != null) {
                        failedFiles++
                        report.appendLine("FAIL $rawPath: $hunkErr")
                        continue
                    }
                    cur
                }

                val (added, removed, diff) = buildCompactUnifiedDiff(rawPath, before.orEmpty(), after, maxLines = 36)
                totalAdded += added
                totalRemoved += removed
                if (!dryRun) {
                    val wr = AssistantFileBackend.writeText(resolved, after)
                    if (wr.isFailure) {
                        failedFiles++
                        report.appendLine("FAIL $rawPath: 写入失败 ${wr.exceptionOrNull()?.message}")
                        continue
                    }
                    undoSnapshots[resolved] = before
                    cb.onFileMutated(rawPath, added, removed)
                }
                okFiles++
                report.appendLine("${if (dryRun) "PREVIEW" else "OK"} $rawPath (+$added -$removed)")
                report.appendLine(diff)
            }

            // 可选内联 verify（省去一轮往返）
            val verifyCmd = args.strOrNull("verify")?.takeIf { it.isNotBlank() }
            var verifyNote = ""
            if (!dryRun && okFiles > 0 && failedFiles == 0 && verifyCmd != null && cb.shellEnabledProvider() && AssistantShellRunner.isAvailable) {
                val destructive = AssistantShellRunner.isDestructiveCommand(verifyCmd)
                val prefix = AssistantShellRunner.commandTrustPrefix(verifyCmd)
                val allowed = (!destructive && cb.isTrustedCommandPrefix(prefix)) ||
                    cb.onRequestShellApproval(verifyCmd, cb.primaryRootProvider(), destructive)
                if (allowed) {
                    val res = AssistantShellRunner.execute(verifyCmd, cwd = cb.primaryRootProvider(), timeoutSec = 45)
                    verifyNote = if (res.succeeded) " · verify 通过" else " · verify exit ${res.exitCode}"
                    report.appendLine("\n## verify: $verifyCmd (exit ${res.exitCode}, ${res.elapsedMs}ms)")
                    report.appendLine(ToolOutputGuard.compactCommandOutput(res.combinedOutput(), maxBytes = 3_200))
                } else {
                    verifyNote = " · verify 已跳过"
                }
            }

            val summary = "${if (dryRun) "预览" else "编辑"} $okFiles 个文件 (+$totalAdded -$totalRemoved)$verifyNote" +
                if (failedFiles > 0) " · $failedFiles 失败" else ""
            AgentToolOutput(
                content = report.toString().trimEnd(),
                isError = okFiles == 0 && failedFiles > 0,
                summary = summary,
                undoLabel = if (undoSnapshots.isNotEmpty()) "撤销本次 ${undoSnapshots.size} 个文件编辑" else null,
                undoAction = if (undoSnapshots.isNotEmpty()) {
                    {
                        runCatching {
                            var restored = 0
                            undoSnapshots.forEach { (p, prev) ->
                                if (prev != null) {
                                    AssistantFileBackend.writeText(p, prev)
                                    restored++
                                }
                            }
                            "已恢复 $restored 个文件"
                        }
                    }
                } else null,
            )
        },
    )

    // 5. run_command & run_checks (desktop only)
    if (AssistantShellRunner.isAvailable) {
        tools += assistantTool(
            name = "run_command",
            description = "执行单条非交互终端命令（默认超时 45 秒；危险命令需确认）。",
            parameters = toolSchema(required = listOf("command")) {
                strProp("command", "要执行的命令")
                strProp("cwd", "可选工作目录（默认当前工作区）")
                intProp("timeoutSec", "超时秒数（默认 45，最大 180）")
                boolProp("fullOutput", "是否返回完整输出（默认 false，超长自动压缩）")
            },
            category = ToolCategory.CODING,
            riskLevel = ToolRiskLevel.MUTATION,
            displayLabel = "运行命令",
        ) { args ->
            if (!cb.shellEnabledProvider()) {
                return@assistantTool errJson("命令执行已在 AI 设置中关闭")
            }
            val cmd = args.str("command").ifBlank { return@assistantTool errJson("command 不能为空") }
            val cwd = args.strOrNull("cwd")?.let { resolveAndCheck(it).getOrNull() } ?: cb.primaryRootProvider()
            val timeout = args.int("timeoutSec", 45).coerceIn(1, 180)
            val full = args.bool("fullOutput", false)
            if (AssistantShellRunner.isDestructiveCommand(cmd)) {
                val ok = cb.onRequestShellApproval(cmd, cwd, true)
                if (!ok) return@assistantTool AgentToolOutput("""{"cancelled":true,"reason":"高风险命令已取消"}""", summary = "已取消高风险命令")
            }
            val res = AssistantShellRunner.execute(cmd, cwd, timeout)
            val raw = res.combinedOutput().ifBlank { "(no output)" }
            AgentToolOutput(
                content = "exit ${res.exitCode} (${res.elapsedMs}ms)\n" +
                    if (full) raw else ToolOutputGuard.compactCommandOutput(raw, maxBytes = 6_000),
                isError = !res.succeeded,
                summary = if (res.succeeded) "完成 · ${res.elapsedMs}ms" else "exit ${res.exitCode} · ${res.elapsedMs}ms",
            )
        }

        tools += assistantTool(
            name = "run_checks",
            description = "并发执行 1~6 条非交互命令/构建/测试检查（默认压缩长日志；危险命令强确认）。",
            parameters = toolSchema(required = listOf("commands")) {
                putJsonObject("commands") {
                    put("type", "array")
                    putJsonObject("items") {
                        put("type", "object")
                        putJsonObject("properties") {
                            strProp("name", "简称")
                            strProp("command", "命令行")
                            strProp("cwd", "可选工作目录")
                            intProp("timeoutSec", "超时秒数（默认 45，最大 180）")
                        }
                        putJsonArray("required") { add("command") }
                    }
                }
                enumProp("outputMode", "compact", "full")
            },
            category = ToolCategory.CODING,
            riskLevel = ToolRiskLevel.MUTATION,
            displayLabel = "运行命令检查",
        ) { args ->
            if (!cb.shellEnabledProvider()) {
                return@assistantTool errJson("命令执行已在 AI 设置中关闭")
            }
            val cmds = (args["commands"] as? JsonArray).orEmpty().take(6)
            if (cmds.isEmpty()) return@assistantTool errJson("commands 不能为空")
            val compact = args.str("outputMode").ifBlank { "compact" } != "full"

            // 若包含任何破坏性命令，额外二次确认
            for (el in cmds) {
                val cmd = (el as? JsonObject)?.str("command").orEmpty()
                if (AssistantShellRunner.isDestructiveCommand(cmd)) {
                    val ok = cb.onRequestShellApproval(cmd, cb.primaryRootProvider(), true)
                    if (!ok) return@assistantTool AgentToolOutput("""{"cancelled":true,"reason":"高风险命令已取消"}""", summary = "已拦截高风险命令")
                }
            }

            val results = coroutineScope {
                cmds.mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    val cmd = o.str("command").ifBlank { return@mapNotNull null }
                    val name = o.str("name").ifBlank { cmd.take(28) }
                    val cwd = o.strOrNull("cwd")?.let { resolveAndCheck(it).getOrNull() } ?: cb.primaryRootProvider()
                    val timeout = o.int("timeoutSec", 45).coerceIn(1, 180)
                    async { name to AssistantShellRunner.execute(cmd, cwd, timeout) }
                }.awaitAll()
            }

            val sb = StringBuilder()
            var failed = 0
            var totalMs = 0L
            results.forEach { (name, res) ->
                totalMs += res.elapsedMs
                if (!res.succeeded) failed++
                sb.appendLine("## $name (exit ${res.exitCode}, ${res.elapsedMs}ms)")
                val raw = res.combinedOutput().ifBlank { "(no output)" }
                sb.appendLine(if (compact) ToolOutputGuard.compactCommandOutput(raw, maxBytes = 4_000) else raw)
            }
            AgentToolOutput(
                content = sb.toString().trimEnd(),
                isError = failed > 0,
                summary = if (failed == 0) "${results.size} 项命令通过 · ${totalMs}ms" else "$failed/${results.size} 项失败 · ${totalMs}ms",
            )
        }
    }
    return tools
}

private fun splitPathAndSpec(raw: String, sep: Char): Pair<String, String?> {
    // 兼容 Windows 盘符 `E:\foo\bar.kt:10-20`
    val startSearch = if (raw.length >= 2 && raw[0].isLetter() && raw[1] == ':') 2 else 0
    val idx = raw.indexOf(sep, startIndex = startSearch)
    return if (idx < 0) raw.trim() to null else raw.substring(0, idx).trim() to raw.substring(idx + 1).trim()
}
