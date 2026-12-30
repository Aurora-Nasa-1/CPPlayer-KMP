package cp.player.app.platform

import cp.player.app.auth.QrPayloadRouter
import cp.player.app.auth.WebViewCookieCollector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URI
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 桌面端 WebView2 / Chromium 独立可见窗口登录实现。
 *
 * 设计要点：
 * - Windows 优先探测 `msedgewebview2.exe`（WebView2 Runtime），其次 `EdgeCore/msedge.exe`、
 *   完整版 Edge / Chrome；若首选内核启动即退或无法暴露调试端口，自动顺位回退下一个内核；
 * - 每次登录创建独立的临时 `--user-data-dir`，会话结束或取消立即销毁进程并递归清理目录；
 * - 全程通过 `Proxy.NO_PROXY` 直连 `127.0.0.1` loopback CDP，绕开全局 HTTP 代理；
 * - 纯 `java.net.Socket` 实现 RFC 6455 loopback WebSocket，不引入 `java.net.http` JDK 模块
 *   或 JCEF 依赖，兼容 15 模块精简 JBR 与 GraalVM Native Image；
 * - 支持 `Network.getCookies`（含 `HttpOnly`）、`localStorageKeys` 与音源 `cookieScript` 提取，
 *   但绝不将任何凭证写入日志。
 */
internal object DesktopWebViewLogin {

    private const val POLL_INTERVAL_MS = 800L
    private const val MAX_LOGIN_DURATION_MS = 5 * 60 * 1000L
    private const val DEVTOOLS_READY_TIMEOUT_MS = 8000L

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /** 按优先级枚举当前平台可用浏览器内核（Windows WebView2 优先）。 */
    fun findCandidateExecutables(): List<String> {
        val os = System.getProperty("os.name", "").lowercase()
        val found = LinkedHashSet<String>()
        when {
            os.contains("win") -> {
                latestVersionExe("C:/Program Files (x86)/Microsoft/EdgeWebView/Application", "msedgewebview2.exe")
                    ?.let(found::add)
                latestVersionExe("C:/Program Files/Microsoft/EdgeWebView/Application", "msedgewebview2.exe")
                    ?.let(found::add)
                latestVersionExe("C:/Program Files (x86)/Microsoft/EdgeCore", "msedge.exe")
                    ?.let(found::add)
                listOf(
                    "C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe",
                    "C:/Program Files/Microsoft/Edge/Application/msedge.exe",
                    "C:/Program Files/Google/Chrome/Application/chrome.exe",
                    "C:/Program Files (x86)/Google/Chrome/Application/chrome.exe",
                    "${System.getenv("LOCALAPPDATA") ?: ""}/Google/Chrome/Application/chrome.exe",
                ).filter { it.isNotBlank() && File(it).isFile }.forEach(found::add)
            }
            os.contains("mac") -> {
                val home = System.getProperty("user.home").orEmpty()
                buildList {
                    add("/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge")
                    add("/Applications/Google Chrome.app/Contents/MacOS/Google Chrome")
                    add("/Applications/Chromium.app/Contents/MacOS/Chromium")
                    if (home.isNotBlank()) {
                        add("$home/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge")
                        add("$home/Applications/Google Chrome.app/Contents/MacOS/Google Chrome")
                        add("$home/Applications/Chromium.app/Contents/MacOS/Chromium")
                    }
                }.filter { File(it).isFile }.forEach(found::add)
            }
            else -> {
                listOf(
                    "/usr/bin/microsoft-edge",
                    "/usr/bin/microsoft-edge-stable",
                    "/usr/bin/google-chrome",
                    "/usr/bin/google-chrome-stable",
                    "/usr/bin/chromium",
                    "/usr/bin/chromium-browser",
                ).filter { File(it).isFile }.forEach(found::add)
            }
        }
        return found.toList()
    }

    suspend fun launch(request: WebViewLoginRequest): WebViewLoginResult = withContext(Dispatchers.IO) {
        if (!request.url.startsWith("https://", ignoreCase = true)) {
            return@withContext WebViewLoginResult.Unavailable("仅支持 https:// 登录地址")
        }
        val candidates = findCandidateExecutables()
        if (candidates.isEmpty()) {
            return@withContext WebViewLoginResult.Unavailable("未检测到可用的 WebView2 / Edge / Chrome 内核")
        }

        var lastError: String? = null
        for (executable in candidates) {
            val attempt = tryRunWithExecutable(executable, request)
            if (attempt != null) return@withContext attempt
            lastError = "无法启动浏览器内核调试会话：${File(executable).name}"
        }
        WebViewLoginResult.Unavailable(lastError ?: "无法启动 WebView2 / 浏览器登录窗口")
    }

    /**
     * 受控「网页等待授权」独立窗口：先打开 `about:blank`，若命中白名单则经 CDP
     * 临时注入当前已登录会话 Cookie 后再跳转到目标确认页；关闭窗口即销毁并清理临时目录。
     */
    suspend fun launchAuthorizedWait(request: AuthorizedWebWaitRequest): AuthorizedWebWaitResult =
        withContext(Dispatchers.IO) {
            if (!request.url.startsWith("https://", ignoreCase = true)) {
                return@withContext AuthorizedWebWaitResult.Unavailable("仅支持 https:// 授权链接")
            }
            val candidates = findCandidateExecutables()
            if (candidates.isEmpty()) {
                return@withContext AuthorizedWebWaitResult.Unavailable(
                    "未检测到可用的 WebView2 / Edge / Chrome 内核，请打开系统浏览器完成确认",
                )
            }
            var lastError: String? = null
            for (executable in candidates) {
                val attempt = tryRunAuthorizedWait(executable, request)
                if (attempt != null) return@withContext attempt
                lastError = "无法启动浏览器内核：${File(executable).name}"
            }
            AuthorizedWebWaitResult.Unavailable(lastError ?: "无法打开授权确认窗口")
        }

    private suspend fun tryRunAuthorizedWait(
        executable: String,
        request: AuthorizedWebWaitRequest,
    ): AuthorizedWebWaitResult? {
        val tempDir = Files.createTempDirectory("cpplayer-qr-auth-${UUID.randomUUID()}").toFile()
        var process: Process? = null
        var ws: LocalCdpWebSocket? = null
        try {
            val injectAllowed = !request.initialCookie.isNullOrBlank() &&
                !request.cookieUrl.isNullOrBlank() &&
                QrPayloadRouter.isCookieInjectionAllowed(request.url, request.allowedUrlPrefixes)

            val args = buildList {
                add(executable)
                add("--app=about:blank")
                add("--user-data-dir=${tempDir.absolutePath}")
                add("--remote-debugging-port=0")
                add("--remote-debugging-address=127.0.0.1")
                add("--window-size=980,720")
                add("--no-first-run")
                add("--no-default-browser-check")
                add("--noerrdialogs")
                add("--disable-extensions")
                add("--disable-features=Translate,MediaRouter")
            }
            process = ProcessBuilder(args)
                .redirectErrorStream(true)
                .start()

            val port = awaitDevToolsPort(process, tempDir, DEVTOOLS_READY_TIMEOUT_MS)
                ?: return null
            val wsUrl = awaitPageTargetWsUrl(process, port, DEVTOOLS_READY_TIMEOUT_MS)
                ?: return null
            ws = LocalCdpWebSocket.connect(wsUrl)
            val cdp = CdpSession(ws)

            if (injectAllowed) {
                val origin = request.cookieUrl!!
                runCatching { cdp.enableNetwork() }
                request.initialCookie!!.split(';').forEach { segment ->
                    val eq = segment.indexOf('=')
                    if (eq <= 0) return@forEach
                    val name = segment.substring(0, eq).trim()
                    val value = segment.substring(eq + 1).trim()
                    if (name.isEmpty() || value.isEmpty()) return@forEach
                    runCatching { cdp.setCookie(name = name, value = value, url = origin) }
                }
            }
            cdp.navigate(request.url)

            val deadline = System.currentTimeMillis() + MAX_LOGIN_DURATION_MS
            while (currentCoroutineContext().isActive && System.currentTimeMillis() < deadline) {
                if (!process.isAlive) {
                    return AuthorizedWebWaitResult.Completed
                }
                delay(POLL_INTERVAL_MS)
            }
            return if (!currentCoroutineContext().isActive) {
                AuthorizedWebWaitResult.Cancelled
            } else {
                AuthorizedWebWaitResult.Completed
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            return if (ws != null) AuthorizedWebWaitResult.Cancelled else null
        } finally {
            runCatching { ws?.close() }
            process?.let { proc ->
                runCatching { proc.destroy() }
                runCatching {
                    if (!proc.waitFor(1500, TimeUnit.MILLISECONDS)) {
                        proc.destroyForcibly()
                        proc.waitFor(1000, TimeUnit.MILLISECONDS)
                    }
                }
            }
            deleteTempDirWithRetry(tempDir)
        }
    }

    /**
     * 使用指定可执行文件启动一次会话。
     * 返回 `null` 表示该内核启动失败或不支持当前参数，可顺位回退下一个内核。
     */
    private suspend fun tryRunWithExecutable(
        executable: String,
        request: WebViewLoginRequest,
    ): WebViewLoginResult? {
        val tempDir = Files.createTempDirectory("cpplayer-webview-login-${UUID.randomUUID()}").toFile()
        var process: Process? = null
        var ws: LocalCdpWebSocket? = null
        try {
            val args = buildList {
                add(executable)
                add("--app=${request.url}")
                add("--user-data-dir=${tempDir.absolutePath}")
                add("--remote-debugging-port=0")
                add("--remote-debugging-address=127.0.0.1")
                add("--window-size=1100,760")
                add("--no-first-run")
                add("--no-default-browser-check")
                add("--noerrdialogs")
                add("--disable-extensions")
                add("--disable-features=Translate,MediaRouter")
                add("--disable-background-timer-throttling")
                request.userAgent?.let { add("--user-agent=$it") }
            }
            process = ProcessBuilder(args)
                .redirectErrorStream(true)
                .start()

            val port = awaitDevToolsPort(process, tempDir, DEVTOOLS_READY_TIMEOUT_MS)
                ?: return null
            val wsUrl = awaitPageTargetWsUrl(process, port, DEVTOOLS_READY_TIMEOUT_MS)
                ?: return null
            ws = LocalCdpWebSocket.connect(wsUrl)
            val cdp = CdpSession(ws)

            val deadline = System.currentTimeMillis() + MAX_LOGIN_DURATION_MS
            var lastSnapshot: CapturedSnapshot? = null

            while (currentCoroutineContext().isActive && System.currentTimeMillis() < deadline) {
                if (!process.isAlive) {
                    return finalizeOnClose(request, lastSnapshot)
                }

                val snapshot = runCatching { captureSnapshot(cdp, request) }.getOrNull()
                if (snapshot != null) {
                    lastSnapshot = snapshot
                    if (isCompleted(request, snapshot)) {
                        return WebViewLoginResult.CookiesCaptured(
                            cookie = snapshot.cookie.orEmpty(),
                            finalUrl = snapshot.currentUrl,
                            localStorage = snapshot.localStorage,
                            scriptResult = snapshot.scriptResult,
                        )
                    }
                }
                delay(POLL_INTERVAL_MS)
            }

            return if (!currentCoroutineContext().isActive) {
                WebViewLoginResult.Cancelled
            } else {
                finalizeOnClose(request, lastSnapshot)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            return if (ws != null) {
                WebViewLoginResult.Cancelled
            } else {
                null
            }
        } finally {
            runCatching { ws?.close() }
            process?.let { proc ->
                runCatching { proc.destroy() }
                runCatching {
                    if (!proc.waitFor(1500, TimeUnit.MILLISECONDS)) {
                        proc.destroyForcibly()
                        proc.waitFor(1000, TimeUnit.MILLISECONDS)
                    }
                }
            }
            deleteTempDirWithRetry(tempDir)
        }
    }

    private data class CapturedSnapshot(
        val currentUrl: String?,
        val cookie: String?,
        val localStorage: Map<String, String>,
        val scriptResult: String?,
    ) {
        val hasAny: Boolean
            get() = !cookie.isNullOrBlank() || localStorage.isNotEmpty() || !scriptResult.isNullOrBlank()
    }

    private fun finalizeOnClose(
        request: WebViewLoginRequest,
        snapshot: CapturedSnapshot?,
    ): WebViewLoginResult {
        if (snapshot == null || !snapshot.hasAny) return WebViewLoginResult.Cancelled
        val satisfied = isCompleted(request, snapshot) ||
            (request.requiredCookieKeys.isEmpty() && request.completionUrlPrefixes.isEmpty())
        return if (satisfied) {
            WebViewLoginResult.CookiesCaptured(
                cookie = snapshot.cookie.orEmpty(),
                finalUrl = snapshot.currentUrl,
                localStorage = snapshot.localStorage,
                scriptResult = snapshot.scriptResult,
            )
        } else {
            WebViewLoginResult.Cancelled
        }
    }

    private fun isCompleted(request: WebViewLoginRequest, snapshot: CapturedSnapshot): Boolean {
        val hasRequired = request.requiredCookieKeys.isNotEmpty() &&
            WebViewCookieCollector.hasAllRequiredKeys(
                cookieHeader = snapshot.cookie,
                requiredKeys = request.requiredCookieKeys,
                localStorage = snapshot.localStorage,
            )
        val matchedCompletion = WebViewCookieCollector.matchesCompletionUrl(
            snapshot.currentUrl,
            request.completionUrlPrefixes,
        )
        return hasRequired || (matchedCompletion && snapshot.hasAny)
    }

    private fun captureSnapshot(cdp: CdpSession, request: WebViewLoginRequest): CapturedSnapshot {
        val cookiePairs = cdp.getCookies(request.cookieUrls)
        val mergedCookie = WebViewCookieCollector.mergeCookiePairs(
            cookies = cookiePairs,
            allowedKeys = request.cookieKeys,
        )
        val currentUrl = cdp.evaluateString("location.href")
        val originAllowed = WebViewCookieCollector.isAllowedOrigin(currentUrl, request.cookieUrls)

        val storageMap = if (originAllowed && request.localStorageKeys.isNotEmpty()) {
            val script = WebViewCookieCollector.buildLocalStorageReadScript(request.localStorageKeys)
            val raw = script?.let { cdp.evaluateString(it) }
            WebViewCookieCollector.parseLocalStorageJson(raw)
        } else {
            emptyMap()
        }

        val scriptResult = if (originAllowed && !request.cookieScript.isNullOrBlank()) {
            val wrapped = WebViewCookieCollector.wrapCookieScript(request.cookieScript)
            cdp.evaluateString(wrapped)?.takeIf { it.isNotBlank() }
        } else {
            null
        }

        return CapturedSnapshot(
            currentUrl = currentUrl,
            cookie = mergedCookie,
            localStorage = storageMap,
            scriptResult = scriptResult,
        )
    }

    private suspend fun awaitDevToolsPort(process: Process, userDataDir: File, timeoutMs: Long): Int? {
        val portFile = File(userDataDir, "DevToolsActivePort")
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (!process.isAlive) return null
            if (portFile.isFile) {
                val firstLine = runCatching { portFile.readLines().firstOrNull()?.trim() }.getOrNull()
                val port = firstLine?.toIntOrNull()
                if (port != null && port in 1..65535) return port
            }
            delay(150)
        }
        return null
    }

    private suspend fun awaitPageTargetWsUrl(process: Process, port: Int, timeoutMs: Long): String? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (!process.isAlive) return null
            val wsUrl = runCatching {
                val conn = (URI("http://127.0.0.1:$port/json/list").toURL()
                    .openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
                    connectTimeout = 1500
                    readTimeout = 1500
                    requestMethod = "GET"
                }
                try {
                    if (conn.responseCode !in 200..299) return@runCatching null
                    val body = conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
                    val targets = json.parseToJsonElement(body).jsonArray
                    val preferred = targets.firstOrNull { item ->
                        val obj = item.jsonObject
                        obj["type"]?.jsonPrimitive?.contentOrNull == "page" &&
                            !obj["webSocketDebuggerUrl"]?.jsonPrimitive?.contentOrNull.isNullOrBlank()
                    } ?: targets.firstOrNull { item ->
                        !item.jsonObject["webSocketDebuggerUrl"]?.jsonPrimitive?.contentOrNull.isNullOrBlank()
                    }
                    preferred?.jsonObject?.get("webSocketDebuggerUrl")?.jsonPrimitive?.contentOrNull
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
            if (!wsUrl.isNullOrBlank()) return wsUrl
            delay(200)
        }
        return null
    }

    private fun latestVersionExe(rootPath: String, exeRelative: String): String? {
        val root = File(rootPath)
        if (!root.isDirectory) return null
        return root.listFiles { file -> file.isDirectory && file.name.firstOrNull()?.isDigit() == true }
            ?.maxByOrNull { versionSortKey(it.name) }
            ?.let { versionDir -> File(versionDir, exeRelative) }
            ?.takeIf { it.isFile }
            ?.absolutePath
    }

    private fun versionSortKey(name: String): String =
        name.split('.').joinToString(".") { part ->
            part.toLongOrNull()?.toString()?.padStart(10, '0') ?: part
        }

    private fun deleteTempDirWithRetry(dir: File) {
        repeat(3) {
            if (!dir.exists()) return
            if (runCatching { dir.deleteRecursively() }.getOrDefault(false)) return
            runCatching { Thread.sleep(250) }
        }
    }

    /** 极简 CDP 命令封装（仅调用 `Network.getCookies` 与 `Runtime.evaluate`）。 */
    private class CdpSession(private val ws: LocalCdpWebSocket) {
        private val nextId = AtomicInteger(1)

        fun getCookies(urls: List<String>): List<Pair<String, String>> {
            val params = buildJsonObject {
                put("urls", JsonArray(urls.map { JsonPrimitive(it) }))
            }
            val result = send("Network.getCookies", params) ?: return emptyList()
            val arr = result["cookies"] as? JsonArray ?: return emptyList()
            return arr.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val value = obj["value"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                name to value
            }
        }

        fun evaluateString(expression: String): String? {
            val params = buildJsonObject {
                put("expression", expression)
                put("returnByValue", true)
                put("awaitPromise", false)
            }
            val result = send("Runtime.evaluate", params) ?: return null
            val remoteObj = result["result"] as? JsonObject ?: return null
            val valueElem: JsonElement = remoteObj["value"] ?: return null
            return when (valueElem) {
                is JsonPrimitive -> valueElem.contentOrNull
                else -> valueElem.toString()
            }
        }

        fun enableNetwork() {
            send("Network.enable", buildJsonObject {})
        }

        fun setCookie(name: String, value: String, url: String) {
            send(
                "Network.setCookie",
                buildJsonObject {
                    put("name", name)
                    put("value", value)
                    put("url", url)
                    put("path", "/")
                    put("secure", true)
                },
            )
        }

        fun navigate(url: String) {
            send(
                "Page.navigate",
                buildJsonObject { put("url", url) },
            )
        }

        private fun send(method: String, params: JsonObject): JsonObject? {
            val id = nextId.getAndIncrement()
            val payload = buildJsonObject {
                put("id", id)
                put("method", method)
                put("params", params)
            }.toString()
            ws.sendText(payload)
            repeat(64) {
                val frame = ws.readText() ?: return null
                val msg = runCatching { json.parseToJsonElement(frame).jsonObject }.getOrNull() ?: return@repeat
                val respId = msg["id"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                if (respId == id) {
                    return msg["result"] as? JsonObject
                }
            }
            return null
        }
    }

    /**
     * 仅限 `127.0.0.1` 的极简 RFC 6455 WebSocket 客户端（零外部依赖、零 `java.net.http` 依赖）。
     */
    private class LocalCdpWebSocket(
        private val socket: Socket,
        private val input: InputStream,
        private val output: OutputStream,
    ) : Closeable {
        private val rng = SecureRandom()

        fun sendText(text: String) {
            sendFrame(opcode = 0x1, payload = text.toByteArray(StandardCharsets.UTF_8))
        }

        fun readText(): String? {
            val message = ByteArrayOutputStream()
            var collecting = false
            while (true) {
                val b0 = input.read()
                if (b0 < 0) return null
                val b1 = input.read()
                if (b1 < 0) return null
                val fin = (b0 and 0x80) != 0
                val opcode = b0 and 0x0F
                val masked = (b1 and 0x80) != 0
                var len = (b1 and 0x7F).toLong()
                when (len) {
                    126L -> {
                        val hi = readByteOrEof()
                        val lo = readByteOrEof()
                        len = ((hi shl 8) or lo).toLong()
                    }
                    127L -> {
                        len = 0L
                        repeat(8) {
                            len = (len shl 8) or readByteOrEof().toLong()
                        }
                    }
                }
                if (len < 0 || len > 16L * 1024 * 1024) return null
                val mask = if (masked) readFully(4) else null
                val payload = readFully(len.toInt())
                if (mask != null) {
                    for (i in payload.indices) {
                        payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
                    }
                }
                when (opcode) {
                    0x8 -> return null // Close
                    0x9 -> sendFrame(opcode = 0xA, payload = payload) // Ping -> Pong
                    0xA -> Unit // Pong
                    0x1 -> {
                        message.reset()
                        message.write(payload)
                        collecting = true
                        if (fin) return message.toString(StandardCharsets.UTF_8.name())
                    }
                    0x0 -> if (collecting) {
                        message.write(payload)
                        if (fin) return message.toString(StandardCharsets.UTF_8.name())
                    }
                }
            }
        }

        private fun sendFrame(opcode: Int, payload: ByteArray) {
            val out = ByteArrayOutputStream(payload.size + 14)
            out.write(0x80 or (opcode and 0x0F))
            val len = payload.size
            when {
                len < 126 -> out.write(0x80 or len)
                len <= 65535 -> {
                    out.write(0x80 or 126)
                    out.write((len ushr 8) and 0xFF)
                    out.write(len and 0xFF)
                }
                else -> {
                    out.write(0x80 or 127)
                    val l = len.toLong()
                    for (shift in 56 downTo 0 step 8) {
                        out.write(((l ushr shift) and 0xFFL).toInt())
                    }
                }
            }
            val mask = ByteArray(4)
            rng.nextBytes(mask)
            out.write(mask)
            for (i in payload.indices) {
                out.write(payload[i].toInt() xor mask[i % 4].toInt())
            }
            synchronized(output) {
                output.write(out.toByteArray())
                output.flush()
            }
        }

        private fun readByteOrEof(): Int {
            val v = input.read()
            if (v < 0) throw EOFException("CDP WebSocket EOF")
            return v
        }

        private fun readFully(count: Int): ByteArray {
            val buf = ByteArray(count)
            var offset = 0
            while (offset < count) {
                val read = input.read(buf, offset, count - offset)
                if (read < 0) throw EOFException("CDP WebSocket EOF")
                offset += read
            }
            return buf
        }

        override fun close() {
            runCatching { socket.close() }
        }

        companion object {
            fun connect(wsUrl: String): LocalCdpWebSocket {
                val uri = URI(wsUrl)
                require(uri.host == "127.0.0.1" || uri.host == "localhost") {
                    "Refusing non-loopback CDP WebSocket host"
                }
                val port = if (uri.port > 0) uri.port else 80
                val path = (uri.rawPath.ifEmpty { "/" }) + (uri.rawQuery?.let { "?$it" }.orEmpty())
                val socket = Socket(Proxy.NO_PROXY)
                socket.connect(InetSocketAddress(uri.host, port), 2500)
                socket.soTimeout = 5000

                val input = BufferedInputStream(socket.getInputStream())
                val output = socket.getOutputStream()
                val keyBytes = ByteArray(16)
                SecureRandom().nextBytes(keyBytes)
                val wsKey = Base64.getEncoder().encodeToString(keyBytes)
                val handshake = buildString {
                    append("GET $path HTTP/1.1\r\n")
                    append("Host: ${uri.host}:$port\r\n")
                    append("Upgrade: websocket\r\n")
                    append("Connection: Upgrade\r\n")
                    append("Sec-WebSocket-Key: $wsKey\r\n")
                    append("Sec-WebSocket-Version: 13\r\n")
                    append("\r\n")
                }
                output.write(handshake.toByteArray(StandardCharsets.US_ASCII))
                output.flush()

                val headerBytes = ByteArrayOutputStream()
                var matched = 0
                val term = byteArrayOf('\r'.code.toByte(), '\n'.code.toByte(), '\r'.code.toByte(), '\n'.code.toByte())
                while (matched < term.size) {
                    val b = input.read()
                    if (b < 0) throw EOFException("CDP WebSocket handshake closed")
                    headerBytes.write(b)
                    matched = if (b.toByte() == term[matched]) matched + 1 else if (b.toByte() == term[0]) 1 else 0
                    if (headerBytes.size() > 16 * 1024) error("CDP handshake headers too large")
                }
                val response = headerBytes.toString(StandardCharsets.US_ASCII.name())
                check(response.startsWith("HTTP/1.1 101")) { "CDP WebSocket upgrade failed" }
                return LocalCdpWebSocket(socket, input, output)
            }
        }
    }
}
