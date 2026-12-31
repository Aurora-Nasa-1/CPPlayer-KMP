package cp.player.core.ai

import cp.player.core.util.platformSynchronized
import io.ktor.client.HttpClient
import kotlinx.serialization.json.JsonObject

/**
 * 多 MCP Server 客户端聚合池（全平台 `Streamable HTTP`，默认 Pure-Lazy 按需挂载）。
 *
 * - 为每个启用的 Server 独立维护连接、会话与工具清单缓存；
 * - 统一命名空间 `mcp__<alias>__<toolName>` 防止多 Server 重名冲突；
 * - 单 Server 失败不拖垮其它 Server 或播放器本身；
 * - 支持轻量底座税估算，供 UI 展示「懒加载 · 首轮 ~N tok」。
 */
class McpClientPool(
    private val httpClientProvider: () -> HttpClient,
) {
    data class CachedServerTools(
        val server: McpServerConfig,
        val tools: List<McpToolDefinition>,
        val error: String? = null,
    )

    private val lock = Any()
    private val clients = LinkedHashMap<String, Pair<String, McpHttpClient>>()
    private val toolCache = LinkedHashMap<String, CachedServerTools>()

    fun namespacedToolName(server: McpServerConfig, rawToolName: String): String =
        "mcp__${server.effectiveAlias()}__${rawToolName.replace(Regex("[^a-zA-Z0-9_-]"), "_")}"

    fun getOrCreateClient(server: McpServerConfig): McpHttpClient? {
        if (!server.isConfigured() || server.transport != McpTransportType.STREAMABLE_HTTP) return null
        val fingerprint = "${server.serverUrl.trim()}|${server.authToken.trim()}"
        return platformSynchronized(lock) {
            val existing = clients[server.id]
            if (existing != null && existing.first == fingerprint) {
                existing.second
            } else {
                McpHttpClient(
                    serverUrl = server.serverUrl.trim(),
                    authToken = server.authToken.trim(),
                    httpClient = httpClientProvider(),
                ).also { clients[server.id] = fingerprint to it }
            }
        }
    }

    /** 懒加载并缓存指定 MCP Server 的工具清单。 */
    suspend fun listTools(server: McpServerConfig, forceRefresh: Boolean = false): Result<List<McpToolDefinition>> {
        if (!forceRefresh) {
            platformSynchronized(lock) { toolCache[server.id] }?.let { cached ->
                if (cached.error == null) return Result.success(cached.tools)
            }
        }
        val client = getOrCreateClient(server)
            ?: return Result.failure(IllegalStateException("暂不支持或未配置该 MCP 服务：${server.name}"))
        val res = client.listTools()
        platformSynchronized(lock) {
            toolCache[server.id] = res.fold(
                onSuccess = { CachedServerTools(server, it, null) },
                onFailure = { CachedServerTools(server, emptyList(), it.message ?: "连接失败") },
            )
        }
        return res
    }

    suspend fun callTool(server: McpServerConfig, toolName: String, arguments: JsonObject): Result<McpToolCallResult> {
        val client = getOrCreateClient(server)
            ?: return Result.failure(IllegalStateException("MCP 服务未启用或不受当前平台支持：${server.name}"))
        return client.callTool(toolName, arguments)
    }

    /** 返回已缓存的工具数量（未拉取过返回 null，不触发网络）。 */
    fun cachedToolCount(serverId: String): Int? =
        platformSynchronized(lock) { toolCache[serverId]?.takeIf { it.error == null }?.tools?.size }

    fun cachedError(serverId: String): String? =
        platformSynchronized(lock) { toolCache[serverId]?.error }

    /** 估算某个 MCP Server 的 schema 底座开销（仅在真正挂载进本轮时消耗）。 */
    fun estimateSchemaTokens(serverId: String): Long {
        val cached = platformSynchronized(lock) { toolCache[serverId] } ?: return 0L
        return cached.tools.sumOf {
            AiUsageTracker.estimateTokens(it.name, it.description, it.inputSchema.toString())
        }
    }

    fun invalidate(serverId: String? = null) {
        platformSynchronized(lock) {
            if (serverId == null) {
                clients.clear()
                toolCache.clear()
            } else {
                clients.remove(serverId)
                toolCache.remove(serverId)
            }
        }
    }
}
