package cp.player.core.ai

/**
 * 纯 Kotlin 零依赖代码大纲与符号切片提取器。
 *
 * - 支持 Kotlin / Java / JS / TS / Python / Go / Rust / C / C++ / Markdown；
 * - 无需原生 Tree-sitter 二进制，Android 与 Desktop 全平台通用；
 * - 提供三种核心能力：
 *   1. `extractOutline`: 提取类/函数/方法/章节签名与精确 `[L起-L止]` 行号；
 *   2. `sliceSymbol`: 按符号名（如 `Foo.bar` / `bar`）切出最新源码与行号，抗编辑漂移；
 *   3. `computeLineRangeEnd`: 利用大括号/缩进锚点定位代码块结束行。
 */
object CodeOutlineExtractor {

    data class SymbolEntry(
        val name: String,
        val qualifiedName: String,
        val kind: String,
        val signature: String,
        val startLine: Int,
        val endLine: Int,
    )

    private val kotlinFunRe = Regex("""^\s*(?:(?:public|private|protected|internal|override|open|abstract|final|suspend|inline|operator|infix|tailrec|external|actual|expect|static)\s+)*(?:fun)\s+(?:<[^>]+>\s+)?(?:[A-Za-z0-9_<>,?.\s]+\.)?([A-Za-z_][A-Za-z0-9_]*)\s*\(""")
    private val kotlinTypeRe = Regex("""^\s*(?:(?:public|private|protected|internal|open|abstract|final|sealed|data|value|enum|annotation|inner|actual|expect)\s+)*(class|interface|object|typealias)\s+([A-Za-z_][A-Za-z0-9_]*)""")
    private val jsClassRe = Regex("""^\s*(?:export\s+)?(?:default\s+)?(?:abstract\s+)?class\s+([A-Za-z_$][A-Za-z0-9_$]*)""")
    private val jsFuncRe = Regex("""^\s*(?:export\s+)?(?:default\s+)?(?:async\s+)?function\s*\*?\s*([A-Za-z_$][A-Za-z0-9_$]*)\s*[<(]""")
    private val jsArrowRe = Regex("""^\s*(?:export\s+)?(?:const|let|var)\s+([A-Za-z_$][A-Za-z0-9_$]*)\s*=\s*(?:async\s*)?(?:\([^)]*\)|[A-Za-z_$][A-Za-z0-9_$]*)\s*=>""")
    private val pyDefRe = Regex("""^(\s*)(?:async\s+)?(def|class)\s+([A-Za-z_][A-Za-z0-9_]*)""")
    private val goDeclRe = Regex("""^\s*(func|type)\s+(?:\([^)]*\)\s*)?([A-Za-z_][A-Za-z0-9_]*)""")
    private val rsDeclRe = Regex("""^\s*(?:pub(?:\([^)]*\))?\s+)?(?:async\s+)?(?:unsafe\s+)?(fn|struct|enum|trait|impl)\s+(?:<[^>]+>\s+)?([A-Za-z_][A-Za-z0-9_]*)""")
    private val cDeclRe = Regex("""^\s*(?:static\s+|inline\s+|extern\s+|const\s+|virtual\s+|typedef\s+)*(?:struct|class|enum|void|int|long|short|char|bool|float|double|size_t|uint\d+_t|int\d+_t|auto|[A-Za-z_][A-Za-z0-9_:*<>]*)\s+([A-Za-z_][A-Za-z0-9_]*)\s*\(""")
    private val javaMethodRe = Regex("""^\s*(?:(?:public|private|protected|static|final|synchronized|abstract|native|default)\s+)+(?:<[^>]+>\s+)?[A-Za-z0-9_<>,?.\[\]]+\s+([A-Za-z_][A-Za-z0-9_]*)\s*\(""")
    private val mdHeadingRe = Regex("""^(#{1,4})\s+(.+)$""")
    private val cControlKeywords = setOf("if", "for", "while", "switch", "catch", "return", "sizeof", "else")

    fun detectLang(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
        "kt", "kts" -> "kotlin"
        "java" -> "java"
        "js", "jsx", "mjs", "cjs", "ts", "tsx", "vue", "svelte" -> "js"
        "py" -> "python"
        "go" -> "go"
        "rs" -> "rust"
        "c", "h", "cpp", "hpp", "cc", "cxx" -> "c"
        "md", "markdown" -> "markdown"
        else -> "generic"
    }

    fun extractSymbols(path: String, content: String): List<SymbolEntry> {
        val lines = content.split('\n')
        val lang = detectLang(path)
        return when (lang) {
            "python" -> extractPythonSymbols(lines)
            "markdown" -> extractMarkdownSymbols(lines)
            else -> extractBraceSymbols(lines, lang)
        }
    }

    /** 输出紧凑骨架字符串（每行 `kind signature [Lstart-Lend]`）。 */
    fun formatOutline(path: String, content: String, maxEntries: Int = 80): String {
        val lines = content.split('\n')
        val symbols = extractSymbols(path, content)
        return buildString {
            appendLine("## $path (${lines.size} lines, ${symbols.size} symbols)")
            if (symbols.isEmpty()) {
                val head = lines.take(12).mapIndexed { i, l -> "${i + 1}: ${l.trimEnd()}" }.joinToString("\n")
                appendLine("(no structural symbols detected; preview first 12 lines)")
                appendLine(head)
            } else {
                symbols.take(maxEntries).forEach { s ->
                    val range = if (s.endLine > s.startLine) "[L${s.startLine}-L${s.endLine}]" else "[L${s.startLine}]"
                    appendLine("  ${s.signature.take(140)} $range")
                }
                if (symbols.size > maxEntries) {
                    appendLine("  ... (+${symbols.size - maxEntries} more symbols omitted)")
                }
            }
        }.trimEnd()
    }

    /** 按符号名精准切片最新源码（支持 `Class.method`、函数名或章节标题片段）。 */
    fun sliceSymbol(path: String, content: String, query: String, maxLines: Int = 180): String? {
        val symbols = extractSymbols(path, content)
        if (symbols.isEmpty()) return null
        val q = query.trim().lowercase()
        val exact = symbols.filter {
            it.qualifiedName.lowercase() == q || it.name.lowercase() == q
        }
        val hits = exact.ifEmpty {
            symbols.filter {
                it.qualifiedName.lowercase().contains(q) || it.name.lowercase().contains(q)
            }
        }
        if (hits.isEmpty()) return null

        val lines = content.split('\n')
        return buildString {
            hits.take(3).forEachIndexed { idx, s ->
                if (idx > 0) appendLine()
                val end = minOf(s.endLine, s.startLine + maxLines - 1, lines.size)
                appendLine("### $path :: ${s.qualifiedName} [L${s.startLine}-L${s.endLine}]")
                for (ln in s.startLine..end) {
                    appendLine("$ln: ${lines[ln - 1].trimEnd('\r')}")
                }
                if (s.endLine > end) {
                    appendLine("... (${s.endLine - end} more lines omitted; use read_slices $path:${end + 1}-${s.endLine})")
                }
            }
            if (hits.size > 3) {
                appendLine("... (+${hits.size - 3} more matches: ${hits.drop(3).joinToString(", ") { "${it.qualifiedName}[L${it.startLine}]" }})")
            }
        }.trimEnd()
    }

    fun sliceLines(path: String, content: String, startLine: Int, endLine: Int, maxLines: Int = 300): String {
        val lines = content.split('\n')
        val total = lines.size
        val s = startLine.coerceIn(1, maxOf(1, total))
        val e = endLine.coerceIn(s, minOf(total, s + maxLines - 1))
        return buildString {
            appendLine("### $path [L$s-L$e / $total]")
            for (ln in s..e) {
                appendLine("$ln: ${lines[ln - 1].trimEnd('\r')}")
            }
            if (endLine > e && e < total) {
                appendLine("... (capped at $maxLines lines; continue with read_slices $path:${e + 1}-${minOf(total, endLine)})")
            }
        }.trimEnd()
    }

    private fun extractMarkdownSymbols(lines: List<String>): List<SymbolEntry> {
        val raw = ArrayList<Triple<Int, Int, String>>()
        var inFence = false
        lines.forEachIndexed { i, line ->
            val trimmed = line.trimStart()
            if (trimmed.startsWith("```")) {
                inFence = !inFence
                return@forEachIndexed
            }
            if (inFence) return@forEachIndexed
            val m = mdHeadingRe.matchEntire(trimmed) ?: return@forEachIndexed
            raw += Triple(i + 1, m.groupValues[1].length, m.groupValues[2].trim())
        }
        return raw.mapIndexed { idx, (start, level, title) ->
            val nextSameOrHigher = raw.drop(idx + 1).firstOrNull { it.second <= level }?.first
            val end = if (nextSameOrHigher != null) nextSameOrHigher - 1 else lines.size
            SymbolEntry(title, title, "heading", "${"#".repeat(level)} $title", start, maxOf(start, end))
        }
    }

    private fun extractPythonSymbols(lines: List<String>): List<SymbolEntry> {
        val entries = ArrayList<SymbolEntry>()
        val scopeStack = ArrayDeque<Pair<Int, String>>()
        lines.forEachIndexed { i, line ->
            val m = pyDefRe.find(line) ?: return@forEachIndexed
            val indent = m.groupValues[1].length
            val kind = m.groupValues[2]
            val name = m.groupValues[3]
            while (scopeStack.isNotEmpty() && scopeStack.last().first >= indent) {
                scopeStack.removeLast()
            }
            val qualified = if (scopeStack.isNotEmpty()) "${scopeStack.last().second}.$name" else name
            var end = i + 1
            for (j in i + 1 until lines.size) {
                val l = lines[j]
                if (l.isBlank() || l.trimStart().startsWith("#")) continue
                val nextIndent = l.takeWhile { it == ' ' || it == '\t' }.length
                if (nextIndent <= indent) break
                end = j + 1
            }
            entries += SymbolEntry(name, qualified, kind, line.trim().take(140), i + 1, maxOf(i + 1, end))
            if (kind == "class") scopeStack.addLast(indent to name)
        }
        return entries
    }

    private fun extractBraceSymbols(lines: List<String>, lang: String): List<SymbolEntry> {
        val entries = ArrayList<SymbolEntry>()
        val classStack = ArrayDeque<Pair<Int, String>>()
        var braceDepth = 0
        var inBlockComment = false

        for (i in lines.indices) {
            val raw = lines[i]
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("//") || trimmed.startsWith("*")) {
                if (trimmed.contains("/*")) inBlockComment = true
                if (trimmed.contains("*/")) inBlockComment = false
                continue
            }
            if (inBlockComment) {
                if (trimmed.contains("*/")) inBlockComment = false
                continue
            }

            // Pop exited class scopes
            while (classStack.isNotEmpty() && braceDepth < classStack.last().first) {
                classStack.removeLast()
            }

            val decl = matchDecl(raw, lang)
            if (decl != null) {
                val (kind, name) = decl
                val qualified = if (classStack.isNotEmpty() && kind != "class" && kind != "interface" && kind != "object" && classStack.last().second != name) {
                    "${classStack.last().second}.$name"
                } else {
                    name
                }
                val endLine = findBraceBlockEnd(lines, i)
                entries += SymbolEntry(name, qualified, kind, trimmed.take(140), i + 1, endLine)
                if (kind in setOf("class", "interface", "object", "struct", "enum", "trait", "impl") && raw.contains('{')) {
                    classStack.addLast((braceDepth + 1) to name)
                }
            }

            braceDepth = (braceDepth + countBracesOutsideStrings(raw)).coerceAtLeast(0)
        }
        return entries
    }

    private fun matchDecl(line: String, lang: String): Pair<String, String>? {
        val trimmed = line.trim()
        if (trimmed.startsWith("if ") || trimmed.startsWith("for ") || trimmed.startsWith("while ") || trimmed.startsWith("when ")) {
            return null
        }
        return when (lang) {
            "kotlin" -> {
                kotlinTypeRe.find(line)?.let { return it.groupValues[1] to it.groupValues[2] }
                kotlinFunRe.find(line)?.let { return "fun" to it.groupValues[1] }
                null
            }
            "java" -> {
                kotlinTypeRe.find(line)?.let { return it.groupValues[1] to it.groupValues[2] }
                javaMethodRe.find(line)?.let {
                    val n = it.groupValues[1]
                    if (n !in cControlKeywords) "method" to n else null
                }
            }
            "js" -> {
                jsClassRe.find(line)?.let { return "class" to it.groupValues[1] }
                jsFuncRe.find(line)?.let { return "function" to it.groupValues[1] }
                jsArrowRe.find(line)?.let { return "function" to it.groupValues[1] }
                null
            }
            "go" -> goDeclRe.find(line)?.let { it.groupValues[1] to it.groupValues[2] }
            "rust" -> rsDeclRe.find(line)?.let { it.groupValues[1] to it.groupValues[2] }
            "c" -> cDeclRe.find(line)?.let {
                val n = it.groupValues[1]
                if (n !in cControlKeywords && !trimmed.endsWith(";")) "func" to n else null
            }
            else -> {
                kotlinTypeRe.find(line)?.let { return it.groupValues[1] to it.groupValues[2] }
                kotlinFunRe.find(line)?.let { return "fun" to it.groupValues[1] }
                jsFuncRe.find(line)?.let { return "function" to it.groupValues[1] }
                null
            }
        }
    }

    private fun findBraceBlockEnd(lines: List<String>, startIdx: Int): Int {
        var sawOpen = false
        var depth = 0
        val limit = minOf(lines.size - 1, startIdx + 500)
        for (j in startIdx..limit) {
            val l = lines[j]
            val delta = countBracesOutsideStrings(l)
            if (l.contains('{')) sawOpen = true
            depth += delta
            if (sawOpen && depth <= 0) return j + 1
            if (!sawOpen && j >= startIdx + 2 && l.trimEnd().endsWith(";")) return j + 1
            if (!sawOpen && j == startIdx && l.contains('=')) return j + 1
        }
        return startIdx + 1
    }

    private fun countBracesOutsideStrings(line: String): Int {
        var delta = 0
        var inSingle = false
        var inDouble = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            if (c == '\\' && (inSingle || inDouble)) {
                i += 2
                continue
            }
            if (!inDouble && c == '\'') inSingle = !inSingle
            else if (!inSingle && c == '"') inDouble = !inDouble
            else if (!inSingle && !inDouble) {
                if (c == '/' && i + 1 < line.length && line[i + 1] == '/') break
                if (c == '{') delta++
                else if (c == '}') delta--
            }
            i++
        }
        return delta
    }
}
