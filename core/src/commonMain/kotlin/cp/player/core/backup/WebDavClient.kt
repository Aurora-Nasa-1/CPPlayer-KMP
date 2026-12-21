package cp.player.core.backup

import cp.player.core.util.PlatformSupport
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * 完整 KMP WebDAV 客户端（基于 Ktor `HttpClient`，支持 Desktop / Android）。
 *
 * 支持标准 RFC 4918 操作：`PROPFIND`、`MKCOL`、`PUT`、`GET`、`DELETE`、`OPTIONS`。
 */
class WebDavClient(
    private val httpClient: HttpClient = HttpClient(),
) {
    private val methodPropfind = HttpMethod("PROPFIND")
    private val methodMkcol = HttpMethod("MKCOL")

    @OptIn(ExperimentalEncodingApi::class)
    private fun authHeader(config: WebDavConfig): String? {
        if (config.username.isBlank() && config.password.isBlank()) return null
        val raw = "${config.username}:${config.password}".encodeToByteArray()
        return "Basic ${Base64.encode(raw)}"
    }

    private fun checkServerUrl(config: WebDavConfig): String {
        val url = WebDavUrlUtils.normalizeServerUrl(config.serverUrl)
        require(url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)) {
            "WebDAV 服务器地址需以 http:// 或 https:// 开头"
        }
        return url
    }

    /** 测试 WebDAV 连接与凭据是否有效。 */
    suspend fun testConnection(config: WebDavConfig): Result<String> = runCatching {
        val baseUrl = checkServerUrl(config)
        val auth = authHeader(config)
        val response = httpClient.request(baseUrl) {
            method = methodPropfind
            header("Depth", "0")
            if (auth != null) header(HttpHeaders.Authorization, auth)
            contentType(ContentType.Application.Xml)
            setBody(PROPFIND_BODY)
        }
        when {
            response.status.value in 200..299 -> "连接成功 (HTTP ${response.status.value})"
            response.status == HttpStatusCode.Unauthorized -> error("认证失败：用户名或密码（应用密码）错误 (401)")
            response.status == HttpStatusCode.Forbidden -> error("无访问权限 (403)")
            response.status == HttpStatusCode.NotFound -> error("服务器地址不存在 (404)")
            response.status == HttpStatusCode.MethodNotAllowed -> {
                // 部分简化服务端不接受根目录 PROPFIND，降级用 OPTIONS 验证
                val optResp = httpClient.request(baseUrl) {
                    method = HttpMethod.Options
                    if (auth != null) header(HttpHeaders.Authorization, auth)
                }
                if (optResp.status.value in 200..299) {
                    "连接成功 (OPTIONS HTTP ${optResp.status.value})"
                } else {
                    error("服务端不支持 WebDAV 或拒绝请求 (HTTP ${response.status.value})")
                }
            }
            else -> error("连接失败 (HTTP ${response.status.value})")
        }
    }

    /** 递归创建远程目录（已存在视为成功）。 */
    suspend fun ensureDirectory(config: WebDavConfig, remoteDir: String = config.remoteDir): Result<Unit> = runCatching {
        val baseUrl = checkServerUrl(config)
        val auth = authHeader(config)
        val normalized = WebDavUrlUtils.normalizeRemoteDir(remoteDir)
        if (normalized == "/") return@runCatching
        val segments = normalized.split('/').filter { it.isNotBlank() }
        var currentPath = ""
        for (seg in segments) {
            currentPath = "$currentPath/$seg"
            val url = WebDavUrlUtils.joinUrl(baseUrl, currentPath, trailingSlash = true)
            val resp = httpClient.request(url) {
                method = methodMkcol
                if (auth != null) header(HttpHeaders.Authorization, auth)
            }
            // 201 Created / 200 / 204 成功；405 Method Not Allowed 表示目录已存在；301/302 重定向亦可
            when (resp.status.value) {
                in 200..299, 301, 302, 405 -> Unit
                401 -> error("认证失败 (401)")
                403 -> error("无权创建目录: $currentPath (403)")
                409 -> error("父目录缺失或路径冲突: $currentPath (409)")
                507 -> error("WebDAV 存储空间不足 (507)")
                else -> error("创建目录失败: $currentPath (HTTP ${resp.status.value})")
            }
        }
    }

    /** 列出远程目录内的全部备份包（按文件名倒序，即最新在前）。 */
    suspend fun listBackups(
        config: WebDavConfig,
        remoteDir: String = config.remoteDir,
    ): Result<List<WebDavRemoteFile>> = runCatching {
        val baseUrl = checkServerUrl(config)
        val auth = authHeader(config)
        val normalized = WebDavUrlUtils.normalizeRemoteDir(remoteDir)
        val dirName = normalized.trimEnd('/').substringAfterLast('/').takeIf { it.isNotBlank() }
        val url = WebDavUrlUtils.joinUrl(baseUrl, normalized, trailingSlash = true)
        val response = httpClient.request(url) {
            method = methodPropfind
            header("Depth", "1")
            if (auth != null) header(HttpHeaders.Authorization, auth)
            contentType(ContentType.Application.Xml)
            setBody(PROPFIND_BODY)
        }
        when {
            response.status == HttpStatusCode.NotFound -> return@runCatching emptyList()
            response.status == HttpStatusCode.Unauthorized -> error("认证失败 (401)")
            response.status == HttpStatusCode.Forbidden -> error("无权限读取备份目录 (403)")
            response.status.value !in 200..299 -> error("读取云端目录失败 (HTTP ${response.status.value})")
        }
        val body = response.bodyAsText()
        WebDavXmlParser.parsePropfindResponse(body, queriedDirName = dirName)
            .filter { it.isBackupArchive }
            .sortedByDescending { it.name }
    }

    /** 上传本地备份包到远程目录。 */
    suspend fun uploadFile(
        config: WebDavConfig,
        localPath: String,
        remoteFileName: String,
        remoteDir: String = config.remoteDir,
    ): Result<Unit> = runCatching {
        val baseUrl = checkServerUrl(config)
        val bytes = PlatformSupport.readBinaryFile(localPath) ?: error("读取本地备份文件失败")
        ensureDirectory(config, remoteDir).getOrThrow()
        val auth = authHeader(config)
        val fullRemotePath = "${WebDavUrlUtils.normalizeRemoteDir(remoteDir).trimEnd('/')}/$remoteFileName"
        val url = WebDavUrlUtils.joinUrl(baseUrl, fullRemotePath)
        val response = httpClient.request(url) {
            method = HttpMethod.Put
            if (auth != null) header(HttpHeaders.Authorization, auth)
            contentType(ContentType.Application.Zip)
            setBody(bytes)
        }
        when (response.status.value) {
            in 200..299 -> Unit
            401 -> error("认证失败 (401)")
            403 -> error("无上传权限 (403)")
            507 -> error("WebDAV 存储空间不足 (507)")
            else -> error("上传失败 (HTTP ${response.status.value})")
        }
    }

    /** 从远程目录下载备份包到本地路径。 */
    suspend fun downloadFile(
        config: WebDavConfig,
        remoteFileName: String,
        destLocalPath: String,
        remoteDir: String = config.remoteDir,
    ): Result<Unit> = runCatching {
        val baseUrl = checkServerUrl(config)
        val auth = authHeader(config)
        val fullRemotePath = "${WebDavUrlUtils.normalizeRemoteDir(remoteDir).trimEnd('/')}/$remoteFileName"
        val url = WebDavUrlUtils.joinUrl(baseUrl, fullRemotePath)
        val response = httpClient.request(url) {
            method = HttpMethod.Get
            if (auth != null) header(HttpHeaders.Authorization, auth)
        }
        when (response.status.value) {
            in 200..299 -> {
                val bytes = response.bodyAsBytes()
                check(PlatformSupport.writeBinaryFile(destLocalPath, bytes)) { "写入本地临时备份文件失败" }
            }
            401 -> error("认证失败 (401)")
            403 -> error("无下载权限 (403)")
            404 -> error("云端备份文件不存在 (404)")
            else -> error("下载失败 (HTTP ${response.status.value})")
        }
    }

    /** 删除远程备份文件。 */
    suspend fun deleteFile(
        config: WebDavConfig,
        remoteFileName: String,
        remoteDir: String = config.remoteDir,
    ): Result<Unit> = runCatching {
        val baseUrl = checkServerUrl(config)
        val auth = authHeader(config)
        val fullRemotePath = "${WebDavUrlUtils.normalizeRemoteDir(remoteDir).trimEnd('/')}/$remoteFileName"
        val url = WebDavUrlUtils.joinUrl(baseUrl, fullRemotePath)
        val response = httpClient.request(url) {
            method = HttpMethod.Delete
            if (auth != null) header(HttpHeaders.Authorization, auth)
        }
        when (response.status.value) {
            in 200..299, 404 -> Unit
            401 -> error("认证失败 (401)")
            403 -> error("无删除权限 (403)")
            else -> error("删除失败 (HTTP ${response.status.value})")
        }
    }

    /** 自动清理超出保留数量上限的旧备份文件。 */
    suspend fun pruneOldBackups(config: WebDavConfig, keepCount: Int = config.maxBackupsToKeep): Int {
        if (keepCount <= 0) return 0
        val list = listBackups(config).getOrNull() ?: return 0
        val toDelete = list.drop(keepCount)
        var deleted = 0
        for (file in toDelete) {
            if (deleteFile(config, file.name).isSuccess) deleted++
        }
        return deleted
    }

    companion object {
        private const val PROPFIND_BODY = """<?xml version="1.0" encoding="utf-8" ?>
<d:propfind xmlns:d="DAV:">
  <d:prop>
    <d:resourcetype/>
    <d:getcontentlength/>
    <d:getlastmodified/>
  </d:prop>
</d:propfind>"""
    }
}
