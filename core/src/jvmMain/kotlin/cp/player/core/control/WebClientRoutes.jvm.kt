package cp.player.core.control

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.defaultForFilePath
import io.ktor.server.response.header
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import java.io.File

/** Wasm 网页客户端的挂载前缀。页面与 API 同源，所以浏览器侧不存在 CORS / 混合内容问题。 */
internal const val WEB_CLIENT_PREFIX = "/web"

/**
 * 可选的磁盘目录覆盖（系统属性）。
 *
 * 未设置时从类路径 `web/` 读取（打包进应用的 `wasmJsBrowserDistribution` 产物）。
 * 开发期把它指到 `app/build/dist/wasmJs/productionExecutable` 即可免打包联调。
 */
internal const val WEB_CLIENT_ROOT_PROPERTY = "cpplayer.web.root"

/**
 * 托管 Wasm 网页客户端的静态文件：`GET /web/…`。
 *
 * ### 鉴权
 * 静态文件本身**不含任何数据**，所以不要求令牌 —— 页面要在拿到令牌**之前**就能加载
 * （令牌由用户通过链接 `#token=…` 的 fragment 带给页面，fragment 不会发给服务器，也不进日志）。
 * 真正的数据仍走 `/api/v1` 下的各端点，由数据面闸门校验。
 * 开关沿用 `exposeDataApi`：数据面关闭时网页客户端也没有意义，一并关掉，避免多一个独立开关。
 *
 * ### 安全
 * 路径里出现 `..` 或反斜杠一律 404，不做「规范化后再判断」，避免绕过。
 */
internal fun Routing.mountWebClient(isOpen: () -> Boolean) {
    get(WEB_CLIENT_PREFIX) { call.respondRedirect("$WEB_CLIENT_PREFIX/") }
    get("$WEB_CLIENT_PREFIX/{path...}") {
        if (!isOpen()) {
            call.respondText("web client disabled", status = HttpStatusCode.Forbidden)
            return@get
        }
        val segments = call.parameters.getAll("path").orEmpty().filter { it.isNotEmpty() }
        if (segments.any { it == ".." || it == "." || '\\' in it }) {
            call.respondText("not found", status = HttpStatusCode.NotFound)
            return@get
        }
        val relative = if (segments.isEmpty()) "index.html" else segments.joinToString("/")
        val bytes = readWebClientAsset(relative)
        if (bytes == null) {
            call.respondText("not found", status = HttpStatusCode.NotFound)
            return@get
        }
        // 开发期频繁重编译，缓存只会带来「改了没生效」；资源体积在局域网内可接受。
        call.response.header(HttpHeaders.CacheControl, "no-cache")
        call.respondBytes(bytes, contentTypeFor(relative))
    }
}

private fun readWebClientAsset(relative: String): ByteArray? {
    System.getProperty(WEB_CLIENT_ROOT_PROPERTY)?.takeIf { it.isNotBlank() }?.let { root ->
        readFromRoot(File(root), relative)?.let { return it }
    }
    // 便携包 / 绿色 zip 的形态：可执行文件旁边放一个 `web/`。
    // 原生镜像里类路径资源要额外注册（GraalVM `-H:IncludeResources`），
    // 所以「把网页放在 exe 同级」比「塞进 jar」更容易在原生构建里可靠工作。
    executableWebRoot()?.let { root -> readFromRoot(root, relative)?.let { return it } }
    val loader = Thread.currentThread().contextClassLoader ?: WEB_CLIENT_LOADER
    return loader.getResourceAsStream("web/$relative")?.use { it.readBytes() }
}

/** 从磁盘目录读；路径解析后必须落在根目录内，避免 `..` 之类绕过。 */
private fun readFromRoot(root: File, relative: String): ByteArray? {
    val rootFile = root.canonicalFile
    val file = File(rootFile, relative).canonicalFile
    if (!file.path.startsWith(rootFile.path + File.separator) || !file.isFile) return null
    return file.readBytes()
}

/**
 * `web/` 相对于**正在运行的可执行文件**的位置。
 *
 * jpackage app-image 里 exe 在 `CPPlayer/`，便携 zip 也保持同样的布局，所以
 * 「exe 同级 /web」对两者都成立。开发期（`java -jar` / Gradle run）通常不存在这个目录，
 * 自然回落到类路径。
 */
private fun executableWebRoot(): File? = runCatching {
    val command = ProcessHandle.current().info().command().orElse(null) ?: return@runCatching null
    File(command).parentFile?.resolve("web")?.takeIf { it.isDirectory }
}.getOrNull()

private val WEB_CLIENT_LOADER: ClassLoader = object {}.javaClass.classLoader

/** `.wasm` 必须是 `application/wasm`，否则浏览器无法走流式编译。 */
private fun contentTypeFor(path: String): ContentType = when {
    path.endsWith(".wasm") -> ContentType("application", "wasm")
    path.endsWith(".mjs") || path.endsWith(".js") -> ContentType.Application.JavaScript
    else -> ContentType.defaultForFilePath(path)
}
