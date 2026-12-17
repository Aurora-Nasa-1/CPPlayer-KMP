package cp.player.core.util

import kotlinx.browser.window
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

private fun jsDateNowMs(): Double = js("Date.now()")
private fun jsLocalYear(epochMs: Double): Int = js("new Date(epochMs).getFullYear()")
private fun jsLocalMonth(epochMs: Double): Int = js("new Date(epochMs).getMonth() + 1")
private fun jsLocalDay(epochMs: Double): Int = js("new Date(epochMs).getDate()")
private fun jsLocalHour(epochMs: Double): Int = js("new Date(epochMs).getHours()")
private fun jsLocalMinute(epochMs: Double): Int = js("new Date(epochMs).getMinutes()")
private fun jsLocalSecond(epochMs: Double): Int = js("new Date(epochMs).getSeconds()")

actual fun currentTimeMillis(): Long = jsDateNowMs().toLong()

actual fun localDateTimeOf(epochMillis: Long): LocalDateTimeParts {
    val ms = epochMillis.toDouble()
    return LocalDateTimeParts(
        year = jsLocalYear(ms),
        month = jsLocalMonth(ms),
        day = jsLocalDay(ms),
        hour = jsLocalHour(ms),
        minute = jsLocalMinute(ms),
        second = jsLocalSecond(ms),
    )
}

/**
 * 浏览器虚拟文件存储（初步适配：内存 + localStorage 前缀持久化，后续可平滑升级为 OPFS / IndexedDB）。
 */
actual object PlatformSupport {
    private const val FILE_KEY_PREFIX = "cp_vfs:"
    private const val BIN_KEY_PREFIX = "cp_vbin:"
    private val files = HashMap<String, String>()
    private val binaryFiles = HashMap<String, ByteArray>()
    private val dirs = HashSet<String>().apply {
        add("/cpplayer")
        add("/cpplayer/modules")
        add("/cpplayer/downloads")
        add("/cpplayer/data")
    }

    private fun norm(path: String): String =
        path.replace('\\', '/').trimEnd('/').ifEmpty { "/" }

    actual fun isPortAvailable(port: Int): Boolean = false

    actual fun findAvailablePort(startPort: Int, maxAttempts: Int): Int? = null

    actual fun modulesDir(context: PlatformContext): String = PlatformInfo.modulesDirectory(context)

    actual fun defaultDownloadsDir(context: PlatformContext): String = PlatformInfo.downloadsDirectory(context)

    actual fun dataDir(context: PlatformContext): String = PlatformInfo.dataDirectory(context)

    actual fun unzipTo(zipPath: String, destDir: String): Boolean = false

    actual fun zipDirTo(dirPath: String, zipPath: String): Boolean = false

    actual fun deleteRecursively(path: String): Boolean {
        val p = norm(path)
        val prefix = "$p/"
        files.keys.removeAll { it == p || it.startsWith(prefix) }
        binaryFiles.keys.removeAll { it == p || it.startsWith(prefix) }
        dirs.removeAll { it == p || it.startsWith(prefix) }
        runCatching {
            val storage = window.localStorage
            val keys = buildList {
                for (i in 0 until storage.length) {
                    val k = storage.key(i)
                    if (k != null && (
                            k == "$FILE_KEY_PREFIX$p" || k.startsWith("$FILE_KEY_PREFIX$prefix") ||
                                k == "$BIN_KEY_PREFIX$p" || k.startsWith("$BIN_KEY_PREFIX$prefix")
                            )
                    ) {
                        add(k)
                    }
                }
            }
            keys.forEach { storage.removeItem(it) }
        }
        return true
    }

    actual fun readTextFile(path: String): String? {
        val p = norm(path)
        files[p]?.let { return it }
        return runCatching { window.localStorage.getItem("$FILE_KEY_PREFIX$p") }
            .getOrNull()
            ?.also { files[p] = it }
    }

    actual fun sha256Hex(path: String): String? = null

    actual fun exists(path: String): Boolean {
        val p = norm(path)
        if (p in dirs || p in files || p in binaryFiles) return true
        return runCatching {
            val storage = window.localStorage
            storage.getItem("$FILE_KEY_PREFIX$p") != null || storage.getItem("$BIN_KEY_PREFIX$p") != null
        }.getOrDefault(false)
    }

    actual fun fileSize(path: String): Long =
        binaryFiles[norm(path)]?.size?.toLong()
            ?: readTextFile(path)?.encodeToByteArray()?.size?.toLong()
            ?: 0L

    actual fun fileLastModified(path: String): Long = 0L

    actual fun ensureDir(path: String): Boolean {
        dirs.add(norm(path))
        return true
    }

    actual fun moveFile(src: String, dest: String): Boolean {
        val bin = readBinaryFile(src)
        if (bin != null) {
            if (!writeBinaryFile(dest, bin)) return false
            deleteRecursively(src)
            return true
        }
        val content = readTextFile(src) ?: return false
        if (!writeTextFile(dest, content)) return false
        deleteRecursively(src)
        return true
    }

    actual fun copyFile(src: String, dest: String): Boolean {
        val bin = readBinaryFile(src)
        if (bin != null) return writeBinaryFile(dest, bin)
        val content = readTextFile(src) ?: return false
        return writeTextFile(dest, content)
    }

    actual fun writeTextFile(path: String, content: String): Boolean {
        val p = norm(path)
        val parent = p.substringBeforeLast('/', "")
        if (parent.isNotEmpty()) dirs.add(parent)
        files[p] = content
        runCatching { window.localStorage.setItem("$FILE_KEY_PREFIX$p", content) }
        return true
    }

    @OptIn(ExperimentalEncodingApi::class)
    actual fun readBinaryFile(path: String): ByteArray? {
        val p = norm(path)
        binaryFiles[p]?.let { return it }
        val encoded = runCatching { window.localStorage.getItem("$BIN_KEY_PREFIX$p") }.getOrNull()
            ?: return null
        return runCatching { Base64.Default.decode(encoded) }
            .getOrNull()
            ?.also { binaryFiles[p] = it }
    }

    @OptIn(ExperimentalEncodingApi::class)
    actual fun writeBinaryFile(path: String, bytes: ByteArray): Boolean {
        val p = norm(path)
        val parent = p.substringBeforeLast('/', "")
        if (parent.isNotEmpty()) dirs.add(parent)
        binaryFiles[p] = bytes
        runCatching { window.localStorage.setItem("$BIN_KEY_PREFIX$p", Base64.Default.encode(bytes)) }
        return true
    }

    actual fun appendTextFile(path: String, line: String): Boolean {
        val existing = readTextFile(path).orEmpty()
        val next = if (existing.isEmpty()) "$line\n" else if (existing.endsWith('\n')) "$existing$line\n" else "$existing\n$line\n"
        return writeTextFile(path, next)
    }

    actual fun resolveEntryPoint(moduleDir: String, entryPoint: String, supportedAbis: List<String>?): String =
        "${norm(moduleDir)}/${entryPoint.trimStart('/')}"

    actual fun validateElfHeader(path: String): String? = null

    actual fun listChildDirectories(dir: String): List<String> {
        val p = norm(dir)
        val prefix = "$p/"
        return dirs.asSequence()
            .filter { it.startsWith(prefix) }
            .map { it.removePrefix(prefix).substringBefore('/') }
            .filter { it.isNotEmpty() }
            .distinct()
            .map { "$prefix$it" }
            .sorted()
            .toList()
    }

    actual fun listChildFiles(dir: String): List<String> {
        val p = norm(dir)
        val prefix = "$p/"
        val known = HashSet<String>()
        files.keys.filter { it.startsWith(prefix) && '/' !in it.removePrefix(prefix) }.forEach(known::add)
        runCatching {
            val storage = window.localStorage
            val fullPrefix = "$FILE_KEY_PREFIX$prefix"
            for (i in 0 until storage.length) {
                val k = storage.key(i) ?: continue
                if (k.startsWith(fullPrefix)) {
                    val rel = k.removePrefix(fullPrefix)
                    if ('/' !in rel) known.add("$prefix$rel")
                }
            }
        }
        return known.sorted()
    }

    actual fun moveDir(src: String, dest: String): Boolean {
        val s = norm(src)
        val d = norm(dest)
        val sPrefix = "$s/"
        val matchingFiles = files.entries.filter { it.key.startsWith(sPrefix) }.toList()
        matchingFiles.forEach { (k, v) ->
            writeTextFile("$d/${k.removePrefix(sPrefix)}", v)
        }
        deleteRecursively(s)
        dirs.add(d)
        return true
    }

    actual fun readEmbeddedLyrics(path: String): String? = null
}
