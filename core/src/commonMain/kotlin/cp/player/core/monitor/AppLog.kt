package cp.player.core.monitor

import cp.player.core.util.currentTimeMillis
import cp.player.core.util.localDateTimeOf
import cp.player.core.util.platformSynchronized
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.concurrent.Volatile

/**
 * 跨平台应用运行时结构化日志环形缓冲区（供软件内日志查看器与诊断报告导出）。
 *
 * 设计要点：
 * - 纯 Kotlin commonMain 实现，零平台依赖（Desktop / Android / 通用测试共用）。
 * - 固定容量环形缓冲区（[MAX_ENTRIES]），防止长时间运行内存膨胀。
 * - 仅记录关键生命周期与排障断点（FlickEngine、USB 独占、音频路由、播放调度、音源与网络异常），
 *   绝不在高频音频回调或 100ms 进度轮询热路径中打点。
 * - 内置轻量脱敏工具 [sanitizeSource]，避免 URL query 中的鉴权令牌进入可复制/导出的日志。
 */
object AppLog {

    const val MAX_ENTRIES = 1200

    enum class Level(val shortLabel: String, val severity: Int) {
        DEBUG("D", 0),
        INFO("I", 1),
        WARN("W", 2),
        ERROR("E", 3),
    }

    enum class Category(val shortLabel: String) {
        FLICK_ENGINE("FLICK"),
        USB_EXCLUSIVE("USB"),
        AUDIO("AUDIO"),
        PLAYBACK("PLAY"),
        PROVIDER("SRC"),
        NETWORK("NET"),
        APP("APP"),
    }

    data class Entry(
        val seq: Long,
        val timestampMs: Long,
        val level: Level,
        val category: Category,
        val tag: String,
        val message: String,
        val detail: String? = null,
    )

    private val lock = Any()
    private val buffer = ArrayDeque<Entry>(MAX_ENTRIES)
    private var nextSeq = 1L

    private val _entriesFlow = MutableStateFlow<List<Entry>>(emptyList())

    /** 实时日志流（按时间升序排列，UI 可按需反转）。 */
    val entriesFlow: StateFlow<List<Entry>> = _entriesFlow.asStateFlow()

    /**
     * 可选的外部平台日志下发回调（例如在宿主启动时桥接到文件日志或调试控制台）。
     * 在锁外调用，避免 I/O 阻塞写入线程。
     */
    @Volatile
    var externalSink: ((Entry) -> Unit)? = null

    fun log(
        level: Level,
        category: Category,
        tag: String,
        message: String,
        detail: String? = null,
        throwable: Throwable? = null,
    ) {
        val mergedDetail = when {
            throwable == null -> detail?.takeIf { it.isNotBlank() }
            detail.isNullOrBlank() -> formatThrowable(throwable)
            else -> "$detail\n${formatThrowable(throwable)}"
        }
        val entry = platformSynchronized(lock) {
            val item = Entry(
                seq = nextSeq++,
                timestampMs = currentTimeMillis(),
                level = level,
                category = category,
                tag = tag,
                message = message,
                detail = mergedDetail,
            )
            if (buffer.size >= MAX_ENTRIES) {
                buffer.removeFirst()
            }
            buffer.addLast(item)
            _entriesFlow.value = buffer.toList()
            item
        }
        externalSink?.let { sink ->
            runCatching { sink(entry) }
        }
    }

    fun d(category: Category, tag: String, message: String, detail: String? = null) {
        log(Level.DEBUG, category, tag, message, detail)
    }

    fun i(category: Category, tag: String, message: String, detail: String? = null) {
        log(Level.INFO, category, tag, message, detail)
    }

    fun w(category: Category, tag: String, message: String, detail: String? = null, throwable: Throwable? = null) {
        log(Level.WARN, category, tag, message, detail, throwable)
    }

    fun e(category: Category, tag: String, message: String, detail: String? = null, throwable: Throwable? = null) {
        log(Level.ERROR, category, tag, message, detail, throwable)
    }

    fun flick(
        level: Level,
        tag: String,
        message: String,
        detail: String? = null,
        throwable: Throwable? = null,
    ) {
        log(level, Category.FLICK_ENGINE, tag, message, detail, throwable)
    }

    fun usb(
        level: Level,
        tag: String,
        message: String,
        detail: String? = null,
        throwable: Throwable? = null,
    ) {
        log(level, Category.USB_EXCLUSIVE, tag, message, detail, throwable)
    }

    fun clear() {
        platformSynchronized(lock) {
            buffer.clear()
            _entriesFlow.value = emptyList()
        }
    }

    fun recent(
        limit: Int = 200,
        categories: Set<Category>? = null,
        minLevel: Level? = null,
        query: String? = null,
    ): List<Entry> {
        val snapshot = _entriesFlow.value
        if (snapshot.isEmpty() || limit <= 0) return emptyList()
        val trimmedQuery = query?.trim()?.lowercase().orEmpty()
        val result = ArrayList<Entry>(minOf(limit, snapshot.size))
        for (i in snapshot.indices.reversed()) {
            if (result.size >= limit) break
            val item = snapshot[i]
            if (categories != null && item.category !in categories) continue
            if (minLevel != null && item.level.severity < minLevel.severity) continue
            if (trimmedQuery.isNotEmpty()) {
                val matched = item.tag.lowercase().contains(trimmedQuery) ||
                    item.message.lowercase().contains(trimmedQuery) ||
                    item.category.shortLabel.lowercase().contains(trimmedQuery) ||
                    (item.detail?.lowercase()?.contains(trimmedQuery) == true)
                if (!matched) continue
            }
            result.add(item)
        }
        return result
    }

    /** 格式化单条时间戳 `HH:mm:ss.SSS`。 */
    fun formatTime(timestampMs: Long): String = runCatching {
        val t = localDateTimeOf(timestampMs)
        val ms = ((timestampMs % 1000L) + 1000L) % 1000L
        "${t.hour.toString().padStart(2, '0')}:" +
            "${t.minute.toString().padStart(2, '0')}:" +
            "${t.second.toString().padStart(2, '0')}." +
            ms.toString().padStart(3, '0')
    }.getOrDefault("--:--:--.---")

    /** 格式化导出时间戳 `YYYY-MM-DD HH:mm:ss.SSS`。 */
    fun formatDateTime(timestampMs: Long): String = runCatching {
        val t = localDateTimeOf(timestampMs)
        val ms = ((timestampMs % 1000L) + 1000L) % 1000L
        "${t.year.toString().padStart(4, '0')}-" +
            "${t.month.toString().padStart(2, '0')}-" +
            "${t.day.toString().padStart(2, '0')} " +
            "${t.hour.toString().padStart(2, '0')}:" +
            "${t.minute.toString().padStart(2, '0')}:" +
            "${t.second.toString().padStart(2, '0')}." +
            ms.toString().padStart(3, '0')
    }.getOrDefault("----/--/-- --:--:--.---")

    /** 将日志列表导出为易读的纯文本格式（便于复制反馈或贴入 Issue）。 */
    fun exportText(entries: List<Entry> = _entriesFlow.value): String {
        if (entries.isEmpty()) return ""
        return buildString(entries.size * 96) {
            entries.forEach { entry ->
                append(formatDateTime(entry.timestampMs))
                append(' ')
                append(entry.level.shortLabel)
                append('/')
                append(entry.category.shortLabel)
                append(" [")
                append(entry.tag)
                append("] ")
                append(entry.message)
                append('\n')
                if (!entry.detail.isNullOrBlank()) {
                    entry.detail.lineSequence().forEach { line ->
                        append("    ")
                        append(line)
                        append('\n')
                    }
                }
            }
        }.trimEnd('\n')
    }

    /**
     * 对播放源 URL/路径做脱敏与压缩：
     * - HTTP(S) URL 保留 `scheme://host/path`，剔除 query 参数中的签名/令牌；
     * - 本地路径仅保留最后两段（避免在导出日志里暴露完整用户名目录）。
     */
    fun sanitizeSource(raw: String?): String {
        if (raw.isNullOrBlank()) return "<empty>"
        val trimmed = raw.trim()
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            val noFragment = trimmed.substringBefore('#')
            val hasQuery = noFragment.contains('?')
            val base = noFragment.substringBefore('?')
            return if (hasQuery) "$base?<redacted>" else base
        }
        val normalized = trimmed.replace('\\', '/')
        val parts = normalized.split('/').filter { it.isNotEmpty() }
        return if (parts.size <= 2) trimmed else ".../${parts.takeLast(2).joinToString("/")}"
    }

    private fun formatThrowable(t: Throwable): String {
        val name = t::class.simpleName ?: "Throwable"
        val msg = t.message?.takeIf { it.isNotBlank() }
        val head = if (msg != null) "$name: $msg" else name
        val cause = t.cause
        return if (cause != null && cause !== t) {
            val causeName = cause::class.simpleName ?: "Throwable"
            val causeMsg = cause.message?.takeIf { it.isNotBlank() }
            val causeText = if (causeMsg != null) "$causeName: $causeMsg" else causeName
            "$head\nCaused by: $causeText"
        } else {
            head
        }
    }
}
