package cp.player.core.dlna

import cp.player.core.control.resolveAdvertisedHost
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.io.RandomAccessFile
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 轻量级局域网 HTTP/1.1 媒体代理（支持 `HEAD` 与 `Range` 断点续传）。
 *
 * 作用：
 * 1. 把本地文件（`file://` / 绝对路径）或 Android `content://` URI 暴露给 DLNA 音箱/电视拉流；
 * 2. 对需要自定义请求头（防盗链 / Referer / Cookie）或 HTTPS 的在线流进行本机明文 HTTP 中继，
 *    兼容多数不支持 HTTPS / 自定义头的老款 DLNA 渲染器。
 */
internal class DlnaMediaProxy(
    private val contentOpener: ((uri: String) -> ContentStream?)? = null,
) {
    data class ContentStream(
        val inputStream: InputStream,
        val length: Long,
        val mimeType: String?,
    )

    private val running = AtomicBoolean(false)
    @Volatile
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var boundPort: Int = 0
    private var acceptThread: Thread? = null
    private val workerPool = Executors.newCachedThreadPool { r ->
        Thread(r, "dlna-proxy-worker").apply { isDaemon = true }
    }
    private val items = ConcurrentHashMap<String, DlnaMediaItem>()

    @Synchronized
    fun ensureStarted(): Int {
        if (running.get() && boundPort > 0) return boundPort
        val socket = ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress("0.0.0.0", 0))
        }
        serverSocket = socket
        boundPort = socket.localPort
        running.set(true)
        acceptThread = Thread({ acceptLoop(socket) }, "dlna-proxy-accept").apply {
            isDaemon = true
            start()
        }
        return boundPort
    }

    /**
     * 若当前媒体必须经本地代理转发则返回代理 URL，否则返回原始 HTTP URL。
     */
    fun prepareMediaUrl(media: DlnaMediaItem, targetHost: String): String {
        val uri = media.uri.trim()
        val isPlainHttp = uri.startsWith("http://", ignoreCase = true)
        val needsProxy = !isPlainHttp || media.headers.isNotEmpty()
        if (!needsProxy) return uri

        val port = ensureStarted()
        val host = resolveLocalIpForTarget(targetHost)
        val ext = guessExtension(media.mimeType, uri)
        val token = UUID.randomUUID().toString().replace("-", "")
        val path = "/dlna/$token.$ext"
        // 只保留最近几条，避免长时间使用积累无效引用
        if (items.size > 6) items.clear()
        items[path] = media
        return "http://$host:$port$path"
    }

    @Synchronized
    fun clear() {
        items.clear()
    }

    @Synchronized
    fun stop() {
        running.set(false)
        items.clear()
        boundPort = 0
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptThread = null
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (running.get()) {
            val client = try {
                socket.accept()
            } catch (_: Throwable) {
                break
            }
            workerPool.execute {
                client.use { handleClient(it) }
            }
        }
    }

    private fun handleClient(socket: Socket) {
        runCatching {
            socket.soTimeout = 15_000
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.ISO_8859_1))
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(' ')
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val rawPath = parts[1].substringBefore('?')

            val reqHeaders = LinkedHashMap<String, String>()
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    reqHeaders[line.substring(0, colon).trim().lowercase()] =
                        line.substring(colon + 1).trim()
                }
            }

            val out = BufferedOutputStream(socket.getOutputStream())
            if (method != "GET" && method != "HEAD") {
                sendStatus(out, "405 Method Not Allowed")
                return
            }

            val media = items[rawPath]
            if (media == null) {
                sendStatus(out, "404 Not Found")
                return
            }

            val rangeHeader = reqHeaders["range"]
            val uri = media.uri.trim()
            when {
                uri.startsWith("http://", ignoreCase = true) || uri.startsWith("https://", ignoreCase = true) ->
                    serveRemote(out, method == "HEAD", media, rangeHeader)
                uri.startsWith("content://", ignoreCase = true) ->
                    serveContentUri(out, method == "HEAD", media, rangeHeader)
                else -> serveLocalFile(out, method == "HEAD", media, rangeHeader)
            }
        }
    }

    private fun serveLocalFile(
        out: BufferedOutputStream,
        headOnly: Boolean,
        media: DlnaMediaItem,
        rangeHeader: String?,
    ) {
        val file = resolveLocalFile(media.uri)
        if (file == null || !file.isFile || !file.canRead()) {
            sendStatus(out, "404 Not Found")
            return
        }
        val total = file.length()
        val range = parseRange(rangeHeader, total)
        if (range == RangeResult.Unsatisfiable) {
            out.write(
                (
                    "HTTP/1.1 416 Range Not Satisfiable\r\n" +
                        "Content-Range: bytes */$total\r\n" +
                        "Connection: close\r\n\r\n"
                    ).toByteArray(Charsets.ISO_8859_1),
            )
            out.flush()
            return
        }
        val (start, endInclusive, isPartial) = when (range) {
            is RangeResult.Valid -> Triple(range.start, range.endInclusive, true)
            RangeResult.None -> Triple(0L, (total - 1L).coerceAtLeast(0L), false)
            RangeResult.Unsatisfiable -> return
        }
        val length = if (total == 0L) 0L else (endInclusive - start + 1L)
        val statusLine = if (isPartial) "206 Partial Content" else "200 OK"
        val headers = buildString {
            append("HTTP/1.1 $statusLine\r\n")
            append("Content-Type: ${media.mimeType}\r\n")
            append("Accept-Ranges: bytes\r\n")
            append("Content-Length: $length\r\n")
            if (isPartial) {
                append("Content-Range: bytes $start-$endInclusive/$total\r\n")
            }
            append("transferMode.dlna.org: Streaming\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(headers.toByteArray(Charsets.ISO_8859_1))
        out.flush()
        if (headOnly || length <= 0L) return

        RandomAccessFile(file, "r").use { raf ->
            raf.seek(start)
            val buf = ByteArray(16 * 1024)
            var remaining = length
            while (remaining > 0L) {
                val read = raf.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                if (read <= 0) break
                out.write(buf, 0, read)
                remaining -= read
            }
            out.flush()
        }
    }

    private fun serveContentUri(
        out: BufferedOutputStream,
        headOnly: Boolean,
        media: DlnaMediaItem,
        rangeHeader: String?,
    ) {
        val opener = contentOpener ?: run {
            sendStatus(out, "404 Not Found")
            return
        }
        val opened = opener(media.uri) ?: run {
            sendStatus(out, "404 Not Found")
            return
        }
        opened.inputStream.use { input ->
            val total = opened.length
            val mime = opened.mimeType?.takeIf { it.isNotBlank() } ?: media.mimeType
            val range = if (total > 0L) parseRange(rangeHeader, total) else RangeResult.None
            if (range == RangeResult.Unsatisfiable) {
                out.write(
                    (
                        "HTTP/1.1 416 Range Not Satisfiable\r\n" +
                            "Content-Range: bytes */$total\r\n" +
                            "Connection: close\r\n\r\n"
                        ).toByteArray(Charsets.ISO_8859_1),
                )
                out.flush()
                return
            }
            val (start, endInclusive, isPartial) = when (range) {
                is RangeResult.Valid -> Triple(range.start, range.endInclusive, true)
                RangeResult.None -> Triple(0L, (total - 1L).coerceAtLeast(0L), false)
                RangeResult.Unsatisfiable -> return
            }
            val length = if (total > 0L) (endInclusive - start + 1L) else -1L
            val headers = buildString {
                append("HTTP/1.1 ${if (isPartial) "206 Partial Content" else "200 OK"}\r\n")
                append("Content-Type: $mime\r\n")
                if (total > 0L) {
                    append("Accept-Ranges: bytes\r\n")
                    append("Content-Length: $length\r\n")
                }
                if (isPartial && total > 0L) {
                    append("Content-Range: bytes $start-$endInclusive/$total\r\n")
                }
                append("transferMode.dlna.org: Streaming\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(headers.toByteArray(Charsets.ISO_8859_1))
            out.flush()
            if (headOnly) return

            if (start > 0L) skipFully(input, start)
            val buf = ByteArray(16 * 1024)
            var remaining = length
            while (remaining != 0L) {
                val maxRead = if (remaining > 0L) minOf(buf.size.toLong(), remaining).toInt() else buf.size
                val read = input.read(buf, 0, maxRead)
                if (read <= 0) break
                out.write(buf, 0, read)
                if (remaining > 0L) remaining -= read
            }
            out.flush()
        }
    }

    private fun serveRemote(
        out: BufferedOutputStream,
        headOnly: Boolean,
        media: DlnaMediaItem,
        rangeHeader: String?,
    ) {
        var conn: HttpURLConnection? = null
        try {
            conn = (URI(media.uri).toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = if (headOnly) "HEAD" else "GET"
                connectTimeout = 10_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 CPPlayer-DLNA/1.0")
                media.headers.forEach { (k, v) -> setRequestProperty(k, v) }
                if (!rangeHeader.isNullOrBlank()) {
                    setRequestProperty("Range", rangeHeader)
                }
            }
            val code = conn.responseCode
            val msg = conn.responseMessage?.takeIf { it.isNotBlank() } ?: "OK"
            if (code !in 200..299) {
                sendStatus(out, "$code $msg")
                return
            }
            val contentType = conn.contentType?.takeIf { it.isNotBlank() } ?: media.mimeType
            val headers = buildString {
                append("HTTP/1.1 $code $msg\r\n")
                append("Content-Type: $contentType\r\n")
                conn.getHeaderField("Content-Length")?.let { append("Content-Length: $it\r\n") }
                conn.getHeaderField("Content-Range")?.let { append("Content-Range: $it\r\n") }
                conn.getHeaderField("Accept-Ranges")?.let { append("Accept-Ranges: $it\r\n") }
                append("transferMode.dlna.org: Streaming\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(headers.toByteArray(Charsets.ISO_8859_1))
            out.flush()
            if (headOnly) return
            conn.inputStream.use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    out.write(buf, 0, read)
                }
                out.flush()
            }
        } catch (_: Throwable) {
            runCatching { sendStatus(out, "502 Bad Gateway") }
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun resolveLocalFile(uri: String): File? = when {
        uri.startsWith("file://", ignoreCase = true) -> runCatching { File(URI(uri)) }.getOrNull()
        else -> File(uri)
    }

    private fun skipFully(input: InputStream, bytes: Long) {
        var left = bytes
        val buf = ByteArray(8192)
        while (left > 0L) {
            val skipped = input.skip(left)
            if (skipped > 0L) {
                left -= skipped
            } else {
                val read = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                if (read <= 0) break
                left -= read
            }
        }
    }

    private fun sendStatus(out: BufferedOutputStream, status: String) {
        out.write(
            ("HTTP/1.1 $status\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                .toByteArray(Charsets.ISO_8859_1),
        )
        out.flush()
    }

    private sealed interface RangeResult {
        data object None : RangeResult
        data object Unsatisfiable : RangeResult
        data class Valid(val start: Long, val endInclusive: Long) : RangeResult
    }

    private fun parseRange(header: String?, total: Long): RangeResult {
        if (header.isNullOrBlank() || total <= 0L) return RangeResult.None
        if (!header.startsWith("bytes=", ignoreCase = true)) return RangeResult.None
        val spec = header.substring(6).substringBefore(',').trim()
        val dash = spec.indexOf('-')
        if (dash < 0) return RangeResult.None
        val startStr = spec.substring(0, dash).trim()
        val endStr = spec.substring(dash + 1).trim()
        return if (startStr.isEmpty()) {
            val suffix = endStr.toLongOrNull() ?: return RangeResult.None
            if (suffix <= 0L) return RangeResult.Unsatisfiable
            val start = (total - suffix).coerceAtLeast(0L)
            RangeResult.Valid(start, total - 1L)
        } else {
            val start = startStr.toLongOrNull() ?: return RangeResult.None
            if (start < 0L || start >= total) return RangeResult.Unsatisfiable
            val end = if (endStr.isEmpty()) total - 1L else endStr.toLongOrNull() ?: return RangeResult.None
            if (end < start) return RangeResult.Unsatisfiable
            RangeResult.Valid(start, end.coerceAtMost(total - 1L))
        }
    }

    private fun resolveLocalIpForTarget(targetHost: String): String {
        if (targetHost.isNotBlank()) {
            runCatching {
                DatagramSocket().use { sock ->
                    sock.connect(InetAddress.getByName(targetHost), 80)
                    sock.localAddress?.hostAddress
                        ?.takeIf { it.isNotBlank() && it != "0.0.0.0" && !it.startsWith("127.") }
                }
            }.getOrNull()?.let { return it }
        }
        return resolveAdvertisedHost("0.0.0.0")
    }

    private fun guessExtension(mimeType: String, uri: String): String {
        val lowerMime = mimeType.lowercase()
        return when {
            lowerMime.contains("flac") -> "flac"
            lowerMime.contains("wav") -> "wav"
            lowerMime.contains("ogg") -> "ogg"
            lowerMime.contains("opus") -> "opus"
            lowerMime.contains("aac") -> "aac"
            lowerMime.contains("mp4") || lowerMime.contains("m4a") -> "m4a"
            lowerMime.contains("mpeg") || lowerMime.contains("mp3") -> "mp3"
            else -> uri.substringBefore('?').substringAfterLast('.', "mp3")
                .lowercase().takeIf { it.length in 2..5 && it.all(Char::isLetterOrDigit) } ?: "mp3"
        }
    }
}
