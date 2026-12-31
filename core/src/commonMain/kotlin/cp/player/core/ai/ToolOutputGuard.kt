package cp.player.core.ai

import cp.player.core.util.PlatformSupport
import cp.player.core.util.currentTimeMillis

/**
 * 工具输出内联上限与溢盘保护（默认 `<=8.8 KB`）。
 *
 * - 常规搜索、骨架与命令输出死守 UTF-8 字节上限，避免单次大输出滚雪球式撑爆 `Cache Read`；
 * - 超出时自动保留头尾关键信息并将完整内容落盘到 `spillDir`，回传一行检索指针供 `read_slices` / `batch_search` 二次精读。
 */
object ToolOutputGuard {
    const val DEFAULT_MAX_INLINE_BYTES = 8_800
    const val DEFAULT_MAX_INLINE_CHARS = 8_800

    data class GuardedOutput(
        val text: String,
        val spilledPath: String? = null,
        val originalBytes: Int = 0,
    )

    fun enforce(
        content: String,
        callId: String,
        toolName: String,
        spillDir: String? = null,
        maxBytes: Int = DEFAULT_MAX_INLINE_BYTES,
        preferHeadTail: Boolean = false,
    ): GuardedOutput {
        val rawBytes = content.encodeToByteArray().size
        if (rawBytes <= maxBytes) {
            return GuardedOutput(text = content, spilledPath = null, originalBytes = rawBytes)
        }

        val spillPath = if (!spillDir.isNullOrBlank()) {
            val safeTool = toolName.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(32)
            val safeCall = callId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(32)
            val target = "$spillDir/spill-${currentTimeMillis()}-$safeTool-$safeCall.txt"
            runCatching {
                PlatformSupport.ensureDir(spillDir)
                if (PlatformSupport.writeTextFile(target, content)) target else null
            }.getOrNull()
        } else {
            null
        }

        val body = if (preferHeadTail) {
            sliceHeadTailUtf8(content, maxBytes - 260)
        } else {
            slicePrefixUtf8(content, maxBytes - 260)
        }
        val kb = ((rawBytes / 102.4).toInt()) / 10.0
        val footer = if (spillPath != null) {
            "\n... [truncated: ${rawBytes}B -> ${maxBytes}B]\nFull output saved: $spillPath (${kb} KB); inspect with read_slices or batch_search"
        } else {
            "\n... [truncated: ${rawBytes}B (${kb} KB); narrow the query, path, or line range]"
        }
        return GuardedOutput(
            text = body + footer,
            spilledPath = spillPath,
            originalBytes = rawBytes,
        )
    }

    /** 紧凑压缩长日志（如 Gradle / npm / test 输出），优先保留错误/警告/汇总行。 */
    fun compactCommandOutput(raw: String, maxBytes: Int = DEFAULT_MAX_INLINE_BYTES): String {
        val lines = raw.lineSequence().toList()
        if (lines.size <= 40 && raw.encodeToByteArray().size <= maxBytes) return raw.trimEnd()

        val keyPattern = Regex(
            "(?i)(error:|exception|failed|failure|caused by|warning:|e: |w: |BUILD (SUCCESSFUL|FAILED)|tests? (passed|failed)|PASS |FAIL |assert|syntaxerror|typeerror|referenceerror)",
        )
        val selected = LinkedHashSet<Int>()
        // 头部 8 行 + 关键报错行 + 尾部 16 行
        for (i in 0 until minOf(8, lines.size)) selected += i
        lines.forEachIndexed { idx, line ->
            if (keyPattern.containsMatchIn(line)) {
                selected += idx
                if (idx + 1 < lines.size) selected += idx + 1
            }
        }
        for (i in maxOf(0, lines.size - 16) until lines.size) selected += i

        val compacted = buildString {
            var prev = -1
            for (idx in selected.sorted()) {
                if (prev >= 0 && idx > prev + 1) {
                    appendLine("... (${idx - prev - 1} lines omitted) ...")
                }
                appendLine(lines[idx])
                prev = idx
            }
        }.trimEnd()
        return enforce(compacted, callId = "cmd", toolName = "compact", maxBytes = maxBytes, preferHeadTail = true).text
    }

    private fun slicePrefixUtf8(text: String, budgetBytes: Int): String {
        val target = budgetBytes.coerceAtLeast(256)
        if (text.encodeToByteArray().size <= target) return text
        val sb = StringBuilder(minOf(text.length, target))
        var used = 0
        for (ch in text) {
            val chBytes = ch.toString().encodeToByteArray().size
            if (used + chBytes > target) break
            sb.append(ch)
            used += chBytes
        }
        return sb.toString().trimEnd()
    }

    private fun sliceHeadTailUtf8(text: String, budgetBytes: Int): String {
        val target = budgetBytes.coerceAtLeast(512)
        val headBudget = (target * 0.42).toInt()
        val tailBudget = target - headBudget - 40
        val head = slicePrefixUtf8(text, headBudget)
        val reversedTail = slicePrefixUtf8(text.reversed(), tailBudget).reversed()
        return "$head\n... (middle omitted) ...\n$reversedTail"
    }
}
