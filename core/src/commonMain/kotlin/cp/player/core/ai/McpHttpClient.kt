package cp.player.core.ai

import cp.player.core.util.createHttpClient
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** 从远端 MCP Server 拉取到的工具定义。 */
data class McpToolDefinition(
    val name: String,
    val description: String,
    val inputSchema: JsonObject,
    val readOnlyHint: Boolean = false,
) {
    fun toAiToolSpec(prefix: String = "mcp_"): AiToolSpec = AiToolSpec(
        name = if (prefix.isNotEmpty() && !name.startsWith(prefix)) "$prefix$name" else name,
        description = description.ifBlank { "外部 MCP 工具：$name" },
        parameters = inputSchema.ifEmpty {
            buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject {})
            }
        },
    )
}

/** 单次 MCP `tools/call` 执行结果。 */
data class McpToolCallResult(
    val content: String,
    val isError: Boolean = false,
)

/**
 * 轻量级 KMP MCP Streamable HTTP 客户端（全平台通用：Android / Desktop / JVM）。
 *
 * 支持标准 JSON 响应与 `text/event-stream` SSE 响应包，自动维护 `Mcp-Session-Id`。
 */
class McpHttpClient(
    private val serverUrl: String,
    private val authToken: String = "",
    private val httpClient: HttpClient = createHttpClient(),
) {
    companion object {
        private const val PROTOCOL_VERSION = "2025-03-26"
        private const val CLIENT_NAME = "CPPlayer"
        private const val CLIENT_VERSION = "1.0.0"
        private const val DEFAULT_TIMEOUT_MS = 12_000L
        private const val CALL_TIMEOUT_MS = 18_000L
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private var requestId = 1
    private var sessionId: String? = null
    private var initialized = false

    /** 完成 MCP 会话握手（幂等）。 */
    suspend fun initialize(): Result<Unit> = runCatching {
        if (initialized) return@runCatching
        val cleanUrl = serverUrl.trim()
        require(cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://")) {
            "MCP 服务地址必须以 http:// 或 https:// 开头"
        }
        val params = buildJsonObject {
            put("protocolVersion", PROTOCOL_VERSION)
            put("capabilities", buildJsonObject {})
            put("clientInfo", buildJsonObject {
                put("name", CLIENT_NAME)
                put("version", CLIENT_VERSION)
            })
        }
        sendRpc(method = "initialize", params = params, timeoutMs = DEFAULT_TIMEOUT_MS).getOrThrow()
        initialized = true
        // notifications/initialized 属于通知，尽力发送即可。
        runCatching {
            val notifyPayload = buildJsonObject {
                put("jsonrpc", "2.0")
                put("method", "notifications/initialized")
            }
            httpClient.post(cleanUrl) {
                applyCommonHeaders()
                setBody(notifyPayload.toString())
                timeout {
                    requestTimeoutMillis = 5_000L
                    connectTimeoutMillis = 5_000L
                    socketTimeoutMillis = 5_000L
                }
            }
        }
    }

    /** 拉取远端 MCP Server 暴露的工具列表。 */
    suspend fun listTools(): Result<List<McpToolDefinition>> = runCatching {
        initialize().getOrThrow()
        val resultObj = sendRpc(
            method = "tools/list",
            params = buildJsonObject {},
            timeoutMs = DEFAULT_TIMEOUT_MS,
        ).getOrThrow()
        val toolsArray = resultObj["tools"]?.jsonArray ?: return@runCatching emptyList()
        toolsArray.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (name.isEmpty()) return@mapNotNull null
            val desc = obj["description"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val schema = (obj["inputSchema"] as? JsonObject) ?: buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject {})
            }
            val readOnlyHint = (obj["annotations"] as? JsonObject)
                ?.get("readOnlyHint")?.jsonPrimitive?.booleanOrNull ?: false
            McpToolDefinition(name = name, description = desc, inputSchema = schema, readOnlyHint = readOnlyHint)
        }
    }

    /** 调用远端 MCP 工具。 */
    suspend fun callTool(name: String, arguments: JsonObject): Result<McpToolCallResult> = runCatching {
        initialize().getOrThrow()
        val params = buildJsonObject {
            put("name", name)
            put("arguments", arguments)
        }
        val resultObj = sendRpc(
            method = "tools/call",
            params = params,
            timeoutMs = CALL_TIMEOUT_MS,
        ).getOrThrow()
        val isError = resultObj["isError"]?.jsonPrimitive?.booleanOrNull ?: false
        val textParts = resultObj["content"]?.jsonArray?.mapNotNull { el ->
            val item = el as? JsonObject ?: return@mapNotNull null
            when (item["type"]?.jsonPrimitive?.contentOrNull) {
                "text" -> item["text"]?.jsonPrimitive?.contentOrNull
                else -> item["text"]?.jsonPrimitive?.contentOrNull ?: item["data"]?.jsonPrimitive?.contentOrNull
            }
        }.orEmpty()
        val content = if (textParts.isNotEmpty()) {
            textParts.joinToString("\n")
        } else {
            resultObj.toString()
        }
        McpToolCallResult(content = content, isError = isError)
    }

    private suspend fun sendRpc(
        method: String,
        params: JsonObject,
        timeoutMs: Long,
    ): Result<JsonObject> = runCatching {
        val id = requestId++
        val payload = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            put("method", method)
            put("params", params)
        }
        val response = httpClient.post(serverUrl.trim()) {
            applyCommonHeaders()
            setBody(payload.toString())
            timeout {
                requestTimeoutMillis = timeoutMs
                connectTimeoutMillis = 8_000L
                socketTimeoutMillis = timeoutMs
            }
        }
        response.headers["Mcp-Session-Id"]?.trim()?.takeIf { it.isNotEmpty() }?.let {
            sessionId = it
        }
        val rawText = response.bodyAsText()
        if (!response.status.isSuccess()) {
            error("MCP HTTP ${response.status.value}: ${rawText.take(240)}")
        }
        val rpcJson = extractJsonFromBody(rawText, response.headers[HttpHeaders.ContentType].orEmpty(), id)
        val root = json.parseToJsonElement(rpcJson).jsonObject
        val errorObj = root["error"] as? JsonObject
        if (errorObj != null) {
            val message = errorObj["message"]?.jsonPrimitive?.contentOrNull ?: errorObj.toString()
            error("MCP $method 失败: $message")
        }
        (root["result"] as? JsonObject) ?: buildJsonObject {}
    }

    private fun io.ktor.client.request.HttpRequestBuilder.applyCommonHeaders() {
        contentType(ContentType.Application.Json)
        header(HttpHeaders.Accept, "application/json, text/event-stream")
        if (authToken.isNotBlank()) {
            header(HttpHeaders.Authorization, "Bearer ${authToken.trim()}")
        }
        sessionId?.takeIf { it.isNotBlank() }?.let {
            header("Mcp-Session-Id", it)
        }
    }

    private fun extractJsonFromBody(body: String, contentTypeHeader: String, targetId: Int): String {
        val trimmed = body.trim()
        if (!contentTypeHeader.contains("text/event-stream", ignoreCase = true) && trimmed.startsWith("{")) {
            return trimmed
        }
        // SSE 分帧提取：优先找含对应 id 或 result/error 的 data 行
        var fallbackData: String? = null
        for (line in trimmed.lineSequence()) {
            val clean = line.trim()
            if (!clean.startsWith("data:")) continue
            val data = clean.removePrefix("data:").trim()
            if (data.isEmpty() || data == "[DONE]" || !data.startsWith("{")) continue
            fallbackData = data
            val parsed = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull() ?: continue
            val idMatch = parsed["id"]?.jsonPrimitive?.contentOrNull == targetId.toString()
            if (idMatch || parsed.containsKey("result") || parsed.containsKey("error")) {
                return data
            }
        }
        return fallbackData ?: trimmed
    }
}
