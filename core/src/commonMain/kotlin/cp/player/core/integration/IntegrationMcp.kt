package cp.player.core.integration

import cp.player.core.playback.PlaybackUiState
import cp.player.core.playback.RepeatMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * MCP Streamable HTTP 响应模型（平台无关）。
 */
sealed interface McpHttpResponse {
    /** 仅包含 JSON-RPC 通知或响应时返回 HTTP `202 Accepted`。 */
    data object Accepted : McpHttpResponse

    /** 标准 JSON-RPC 响应体。 */
    data class Json(val body: String, val status: Int = 200) : McpHttpResponse
}

/**
 * 无状态 MCP（Model Context Protocol）JSON-RPC 2.0 处理器。
 *
 * ### 协议兼容性
 * - 支持 Streamable HTTP（`POST /mcp`），兼容 `2025-06-18` / `2025-03-26` / `2024-11-05`；
 * - 支持单条请求、通知以及 JSON-RPC 批处理数组；
 * - 复用 [IntegrationService] 用例层：读工具只需 `exposeMcp = true`，
 *   播控写工具仍受 `allowRemoteControl` 二次把关，并严格派发到 `controlDispatcher`。
 *
 * ### 安全边界
 * 遵循与 REST 数据面同一纪律：不暴露 Cookie、登录凭据或上游签名 URL。
 */
internal class IntegrationMcpHandler(
    private val service: IntegrationService,
) {
    suspend fun handle(rawBody: String): McpHttpResponse {
        if (rawBody.isBlank()) {
            return errorResponse(JsonNull, ERR_PARSE, "请求体不能为空", status = 400)
        }
        val parsed = runCatching { McpJson.parseToJsonElement(rawBody) }.getOrElse { e ->
            return errorResponse(JsonNull, ERR_PARSE, "无效 JSON：${e.message}", status = 400)
        }
        return when (parsed) {
            is JsonObject -> {
                val res = handleSingle(parsed)
                if (res == null) McpHttpResponse.Accepted
                else McpHttpResponse.Json(McpJson.encodeToString(JsonElement.serializer(), res))
            }

            is JsonArray -> {
                if (parsed.isEmpty()) {
                    return errorResponse(JsonNull, ERR_INVALID_REQUEST, "批处理数组不能为空", status = 400)
                }
                val responses = ArrayList<JsonObject>(parsed.size)
                for (item in parsed) {
                    val res = if (item is JsonObject) {
                        handleSingle(item)
                    } else {
                        jsonRpcError(JsonNull, ERR_INVALID_REQUEST, "批处理元素必须是 JSON 对象")
                    }
                    if (res != null) responses.add(res)
                }
                if (responses.isEmpty()) McpHttpResponse.Accepted
                else McpHttpResponse.Json(
                    McpJson.encodeToString(JsonElement.serializer(), JsonArray(responses)),
                )
            }

            else -> errorResponse(JsonNull, ERR_INVALID_REQUEST, "请求体必须是 JSON 对象或数组", status = 400)
        }
    }

    private suspend fun handleSingle(obj: JsonObject): JsonObject? {
        val jsonrpc = obj["jsonrpc"]?.jsonPrimitiveOrNull()?.contentOrNull
        val id = obj["id"]
        val method = obj["method"]?.jsonPrimitiveOrNull()?.contentOrNull

        if (jsonrpc != JSON_RPC_VERSION) {
            return jsonRpcError(id ?: JsonNull, ERR_INVALID_REQUEST, "jsonrpc 必须为 \"2.0\"")
        }

        // 没有 method 通常是客户端发回的响应，按规范静默接受
        if (method == null) {
            return if (id == null) null
            else jsonRpcError(id, ERR_INVALID_REQUEST, "缺少 method 字段")
        }

        // 没有 id 属于通知（如 notifications/initialized / notifications/cancelled），不返回响应体
        if (id == null) {
            return null
        }

        val params = obj["params"] as? JsonObject ?: JsonObject(emptyMap())
        return when (method) {
            "initialize" -> handleInitialize(id, params)
            "ping" -> jsonRpcResult(id, buildJsonObject {})
            "tools/list" -> jsonRpcResult(id, buildJsonObject { put("tools", toolDefinitions()) })
            "tools/call" -> handleToolCall(id, params)
            else -> jsonRpcError(id, ERR_METHOD_NOT_FOUND, "不支持的方法：$method")
        }
    }

    private fun handleInitialize(id: JsonElement, params: JsonObject): JsonObject {
        val requestedVersion = params["protocolVersion"]?.jsonPrimitiveOrNull()?.contentOrNull
        val negotiated = if (requestedVersion in SUPPORTED_PROTOCOL_VERSIONS) {
            requestedVersion!!
        } else {
            DEFAULT_PROTOCOL_VERSION
        }
        return jsonRpcResult(
            id,
            buildJsonObject {
                put("protocolVersion", negotiated)
                putJsonObject("capabilities") {
                    putJsonObject("tools") {
                        put("listChanged", false)
                    }
                }
                putJsonObject("serverInfo") {
                    put("name", INTEGRATION_APP_NAME)
                    put("version", MCP_SERVER_VERSION)
                }
                put(
                    "instructions",
                    "CPPlayer 音乐播放器控制服务。可读取播放状态、歌词、音源列表、搜索音乐并（在用户开启「允许远程控制播放」后）控制播放与队列。",
                )
            },
        )
    }

    private suspend fun handleToolCall(id: JsonElement, params: JsonObject): JsonObject {
        val name = params["name"]?.jsonPrimitiveOrNull()?.contentOrNull
            ?: return jsonRpcError(id, ERR_INVALID_PARAMS, "缺少工具名 name")
        val args = params["arguments"] as? JsonObject ?: JsonObject(emptyMap())

        return try {
            val outcome = dispatchTool(name, args)
            if (outcome == null) {
                jsonRpcError(id, ERR_INVALID_PARAMS, "未知工具：$name")
            } else {
                jsonRpcResult(id, outcome.toMcpResult())
            }
        } catch (e: Throwable) {
            jsonRpcResult(id, ToolCallOutcome.error("执行工具失败：${e.message ?: e::class.simpleName}").toMcpResult())
        }
    }

    private suspend fun dispatchTool(name: String, args: JsonObject): ToolCallOutcome? = when (name) {
        // ---- 只读工具 ----
        TOOL_GET_PLAYBACK_STATE -> ToolCallOutcome.ok(buildPlaybackSnapshotJson(service.playbackStates().value))

        TOOL_GET_CURRENT_LYRICS -> {
            val includeTtml = args.bool("includeTtml") ?: false
            when (val res = service.playbackLyrics()) {
                is IntegrationResult.Ok -> {
                    val dto = res.value
                    ToolCallOutcome.ok(
                        buildJsonObject {
                            put("title", dto.title)
                            put("artist", dto.artist)
                            put("album", dto.album)
                            put("durationMs", dto.durationMs)
                            put("isPlaying", dto.isPlaying)
                            put("positionMs", dto.positionMs)
                            put("sourceId", dto.sourceId)
                            put("sourceName", dto.sourceName)
                            put("hasWordLevel", dto.hasWordLevel)
                            put("lrc", dto.lrc)
                            if (includeTtml) put("ttml", dto.ttml)
                        },
                    )
                }

                is IntegrationResult.Failure -> ToolCallOutcome.error(res.message)
            }
        }

        TOOL_SEARCH_MUSIC -> {
            val keywords = args.string("keywords")?.trim().orEmpty()
            if (keywords.isEmpty()) {
                return ToolCallOutcome.error("keywords 不能为空")
            }
            val type = parseSearchType(args["type"])
                ?: return ToolCallOutcome.error("不支持的 type，可用：song / album / artist / playlist")
            val limit = (args.int("limit") ?: 10).coerceIn(1, 50)
            when (val res = service.search(SearchRequestDto(keywords = keywords, type = type, limit = limit))) {
                is IntegrationResult.Ok -> ToolCallOutcome.ok(
                    McpJson.encodeToJsonElement(SearchResponseDto.serializer(), res.value),
                )

                is IntegrationResult.Failure -> ToolCallOutcome.error(res.message)
            }
        }

        TOOL_GET_TRACK_DETAIL -> {
            val mediaId = args.string("mediaId").orEmpty()
            when (val res = service.track(mediaId)) {
                is IntegrationResult.Ok -> ToolCallOutcome.ok(
                    McpJson.encodeToJsonElement(TrackDto.serializer(), res.value),
                )

                is IntegrationResult.Failure -> ToolCallOutcome.error(res.message)
            }
        }

        TOOL_LIST_PROVIDERS -> {
            val meta = service.meta()
            val providers = service.providers()
            ToolCallOutcome.ok(
                buildJsonObject {
                    put("loggedIn", meta.loggedIn)
                    put("activeProvider", meta.provider?.let { McpJson.encodeToJsonElement(ProviderRefDto.serializer(), it) } ?: JsonNull)
                    put("remoteControlEnabled", service.remoteControlEnabled())
                    put("providers", McpJson.encodeToJsonElement(ProvidersDto.serializer(), providers).jsonObject["providers"] ?: JsonArray(emptyList()))
                },
            )
        }

        // ---- 播控写工具（均受 allowRemoteControl 把关） ----
        TOOL_CONTROL_PLAYBACK -> {
            val action = args.string("action")?.trim().orEmpty()
            val res = when (action) {
                "toggle" -> service.togglePlayback()
                else -> service.playbackAction(action)
            }
            res.toToolOutcome()
        }

        TOOL_PLAY_TRACKS -> {
            val ids = args.stringList("mediaIds")
                ?: return ToolCallOutcome.error("mediaIds 必须是字符串数组")
            val startIndex = args.int("startIndex") ?: 0
            service.playbackQueue(QueueRequestDto(mediaIds = ids, startIndex = startIndex, mode = QueueMode.REPLACE))
                .toToolOutcome()
        }

        TOOL_ADD_TO_QUEUE -> {
            val ids = args.stringList("mediaIds")
                ?: return ToolCallOutcome.error("mediaIds 必须是字符串数组")
            service.playbackQueue(QueueRequestDto(mediaIds = ids, mode = QueueMode.APPEND))
                .toToolOutcome()
        }

        TOOL_ADD_NEXT_TO_QUEUE -> {
            val ids = args.stringList("mediaIds")
                ?: return ToolCallOutcome.error("mediaIds 必须是字符串数组")
            service.playbackQueue(QueueRequestDto(mediaIds = ids, mode = QueueMode.NEXT))
                .toToolOutcome()
        }

        TOOL_SEEK_TO -> {
            val positionMs = args.long("positionMs")
                ?: return ToolCallOutcome.error("positionMs 必须是整数毫秒值")
            service.seekTo(positionMs).toToolOutcome()
        }

        TOOL_SET_VOLUME -> {
            val volume = args.double("volume")?.toFloat()
                ?: return ToolCallOutcome.error("volume 必须是 0.0..1.0 的数字")
            service.setVolume(volume).toToolOutcome()
        }

        TOOL_SET_PLAYBACK_MODE -> {
            val repeatModeRaw = args.string("repeatMode")
            val repeatMode = if (repeatModeRaw != null) {
                RepeatMode.entries.firstOrNull { it.name.equals(repeatModeRaw, ignoreCase = true) }
                    ?: return ToolCallOutcome.error("无效 repeatMode：$repeatModeRaw，可用：OFF / ONE / ALL")
            } else {
                null
            }
            val shuffle = args.bool("shuffle")
            service.setPlaybackMode(repeatMode, shuffle).toToolOutcome()
        }

        TOOL_PLAY_AT_INDEX -> {
            val index = args.int("index")
                ?: return ToolCallOutcome.error("index 必须是整数下标（0 起）")
            service.playAt(index).toToolOutcome()
        }

        else -> null
    }

    private fun buildPlaybackSnapshotJson(state: PlaybackUiState): JsonObject = buildJsonObject {
        put("isPlaying", state.isPlaying)
        put("positionMs", state.positionMs)
        put("durationMs", state.durationMs)
        put("currentIndex", state.currentIndex)
        put("queueLength", state.queue.size)
        put("repeatMode", state.repeatMode.name)
        put("shuffle", state.shuffleEnabled)
        put("volume", state.volume)
        put("qualityLevel", state.qualityLevel)
        put("playbackSpeed", state.playbackSpeed)
        put("isFavorite", state.isFavorite)
        put("remoteControlEnabled", service.remoteControlEnabled())
        put(
            "currentTrack",
            state.currentTrack?.let { t ->
                buildJsonObject {
                    put("mediaId", t.id)
                    put("name", t.name)
                    put("artist", t.artist)
                    put("album", t.album)
                    put("coverUrl", t.coverUrl)
                    put("durationMs", t.durationMs)
                }
            } ?: JsonNull,
        )
        putJsonArray("queue") {
            state.queue.take(MAX_QUEUE_PREVIEW).forEachIndexed { i, item ->
                add(
                    buildJsonObject {
                        put("index", i)
                        put("mediaId", item.mediaId)
                        put("title", item.title)
                        put("artist", item.artist)
                        put("durationMs", item.durationMs)
                    },
                )
            }
        }
    }

    private fun IntegrationResult<PlaybackDto>.toToolOutcome(): ToolCallOutcome = when (this) {
        is IntegrationResult.Ok -> ToolCallOutcome.ok(buildPlaybackSnapshotJson(service.playbackStates().value))
        is IntegrationResult.Failure -> ToolCallOutcome.error(message)
    }

    private fun parseSearchType(element: JsonElement?): Int? {
        if (element == null || element is JsonNull) return SEARCH_TYPE_SONG
        val prim = element.jsonPrimitiveOrNull() ?: return null
        prim.intOrNull?.let { return it.takeIf { v -> v in SUPPORTED_SEARCH_TYPES } }
        return when (prim.contentOrNull?.lowercase()) {
            "song", "track" -> SEARCH_TYPE_SONG
            "album" -> SEARCH_TYPE_ALBUM
            "artist", "singer" -> SEARCH_TYPE_ARTIST
            "playlist" -> SEARCH_TYPE_PLAYLIST
            else -> null
        }
    }

    private fun toolDefinitions(): JsonArray = buildJsonArray {
        add(
            toolDef(
                name = TOOL_GET_PLAYBACK_STATE,
                description = "获取 CPPlayer 当前播放状态、曲目信息、音量/倍速/循环模式以及队列前 $MAX_QUEUE_PREVIEW 首。",
                inputSchema = objectSchema {},
                readOnly = true,
            ),
        )
        add(
            toolDef(
                name = TOOL_GET_CURRENT_LYRICS,
                description = "获取当前正在播放曲目的歌词（默认返回 LRC，可选返回逐字 TTML）。",
                inputSchema = objectSchema {
                    putJsonObject("includeTtml") {
                        put("type", "boolean")
                        put("description", "是否同时返回 AMLL/Apple Music 格式的逐字 TTML 歌词，默认 false")
                    }
                },
                readOnly = true,
            ),
        )
        add(
            toolDef(
                name = TOOL_SEARCH_MUSIC,
                description = "在当前活跃音源中搜索歌曲、专辑、歌手或歌单，返回带 mediaId 的结果供后续点播。",
                inputSchema = objectSchema(required = listOf("keywords")) {
                    putJsonObject("keywords") {
                        put("type", "string")
                        put("description", "搜索关键词")
                    }
                    putJsonObject("type") {
                        put("type", "string")
                        put("description", "搜索类型：song（默认）/ album / artist / playlist")
                        putJsonArray("enum") { add(JsonPrimitive("song")); add(JsonPrimitive("album")); add(JsonPrimitive("artist")); add(JsonPrimitive("playlist")) }
                    }
                    putJsonObject("limit") {
                        put("type", "integer")
                        put("description", "返回条数上限（1..50，默认 10）")
                    }
                },
                readOnly = true,
            ),
        )
        add(
            toolDef(
                name = TOOL_GET_TRACK_DETAIL,
                description = "按 mediaId 获取单曲详情。",
                inputSchema = objectSchema(required = listOf("mediaId")) {
                    putJsonObject("mediaId") {
                        put("type", "string")
                        put("description", "曲目 ID，格式如 netease://song/12345")
                    }
                },
                readOnly = true,
            ),
        )
        add(
            toolDef(
                name = TOOL_LIST_PROVIDERS,
                description = "列出已加载的音源、当前活跃音源及登录态（不含凭据）与远程播控开关状态。",
                inputSchema = objectSchema {},
                readOnly = true,
            ),
        )
        add(
            toolDef(
                name = TOOL_CONTROL_PLAYBACK,
                description = "控制播放：play / pause / toggle / next / previous（需开启「允许远程控制播放」）。",
                inputSchema = objectSchema(required = listOf("action")) {
                    putJsonObject("action") {
                        put("type", "string")
                        put("description", "播控动作")
                        putJsonArray("enum") {
                            add(JsonPrimitive("play"))
                            add(JsonPrimitive("pause"))
                            add(JsonPrimitive("toggle"))
                            add(JsonPrimitive("next"))
                            add(JsonPrimitive("previous"))
                        }
                    }
                },
                readOnly = false,
            ),
        )
        add(
            toolDef(
                name = TOOL_PLAY_TRACKS,
                description = "用指定 mediaIds 替换当前播放队列并从 startIndex 开始播放（需开启「允许远程控制播放」）。",
                inputSchema = objectSchema(required = listOf("mediaIds")) {
                    putJsonObject("mediaIds") {
                        put("type", "array")
                        putJsonObject("items") { put("type", "string") }
                        put("description", "曲目 mediaId 列表（1..$MAX_TRACK_BATCH_SIZE 首）")
                    }
                    putJsonObject("startIndex") {
                        put("type", "integer")
                        put("description", "起始播放下标（0 起，默认 0）")
                    }
                },
                readOnly = false,
            ),
        )
        add(
            toolDef(
                name = TOOL_ADD_TO_QUEUE,
                description = "追加指定 mediaIds 到队列末尾，不打断当前播放（需开启「允许远程控制播放」）。",
                inputSchema = objectSchema(required = listOf("mediaIds")) {
                    putJsonObject("mediaIds") {
                        put("type", "array")
                        putJsonObject("items") { put("type", "string") }
                        put("description", "要追加的曲目 mediaId 列表")
                    }
                },
                readOnly = false,
            ),
        )
        add(
            toolDef(
                name = TOOL_ADD_NEXT_TO_QUEUE,
                description = "将指定 mediaIds 插到当前曲目之后作为下一首播放，保持相对顺序（需开启「允许远程控制播放」）。",
                inputSchema = objectSchema(required = listOf("mediaIds")) {
                    putJsonObject("mediaIds") {
                        put("type", "array")
                        putJsonObject("items") { put("type", "string") }
                        put("description", "要插播的曲目 mediaId 列表")
                    }
                },
                readOnly = false,
            ),
        )
        add(
            toolDef(
                name = TOOL_SEEK_TO,
                description = "跳转到当前曲目的指定进度（毫秒）（需开启「允许远程控制播放」）。",
                inputSchema = objectSchema(required = listOf("positionMs")) {
                    putJsonObject("positionMs") {
                        put("type", "integer")
                        put("description", "目标播放位置（毫秒，>= 0）")
                    }
                },
                readOnly = false,
            ),
        )
        add(
            toolDef(
                name = TOOL_SET_VOLUME,
                description = "设置播放器音量（0.0 到 1.0）（需开启「允许远程控制播放」）。",
                inputSchema = objectSchema(required = listOf("volume")) {
                    putJsonObject("volume") {
                        put("type", "number")
                        put("description", "音量值，范围 0.0..1.0")
                    }
                },
                readOnly = false,
            ),
        )
        add(
            toolDef(
                name = TOOL_SET_PLAYBACK_MODE,
                description = "设置循环模式（OFF / ONE / ALL）与随机播放开关（需开启「允许远程控制播放」）。",
                inputSchema = objectSchema {
                    putJsonObject("repeatMode") {
                        put("type", "string")
                        put("description", "循环模式：OFF / ONE / ALL")
                        putJsonArray("enum") {
                            add(JsonPrimitive("OFF"))
                            add(JsonPrimitive("ONE"))
                            add(JsonPrimitive("ALL"))
                        }
                    }
                    putJsonObject("shuffle") {
                        put("type", "boolean")
                        put("description", "是否开启随机播放")
                    }
                },
                readOnly = false,
            ),
        )
        add(
            toolDef(
                name = TOOL_PLAY_AT_INDEX,
                description = "跳转到当前播放队列的指定下标（0 起）播放（需开启「允许远程控制播放」）。",
                inputSchema = objectSchema(required = listOf("index")) {
                    putJsonObject("index") {
                        put("type", "integer")
                        put("description", "队列下标（0 起）")
                    }
                },
                readOnly = false,
            ),
        )
    }

    private fun toolDef(
        name: String,
        description: String,
        inputSchema: JsonObject,
        readOnly: Boolean,
    ): JsonObject = buildJsonObject {
        put("name", name)
        put("description", description)
        put("inputSchema", inputSchema)
        putJsonObject("annotations") {
            put("readOnlyHint", readOnly)
            put("destructiveHint", false)
            put("openWorldHint", name == TOOL_SEARCH_MUSIC || name == TOOL_GET_TRACK_DETAIL)
        }
    }

    private fun objectSchema(
        required: List<String> = emptyList(),
        properties: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit,
    ): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties", properties)
        if (required.isNotEmpty()) {
            putJsonArray("required") {
                required.forEach { add(JsonPrimitive(it)) }
            }
        }
    }

    private fun jsonRpcResult(id: JsonElement, result: JsonElement): JsonObject = buildJsonObject {
        put("jsonrpc", JSON_RPC_VERSION)
        put("id", id)
        put("result", result)
    }

    private fun jsonRpcError(id: JsonElement, code: Int, message: String): JsonObject = buildJsonObject {
        put("jsonrpc", JSON_RPC_VERSION)
        put("id", id)
        putJsonObject("error") {
            put("code", code)
            put("message", message)
        }
    }

    private fun errorResponse(id: JsonElement, code: Int, message: String, status: Int): McpHttpResponse.Json =
        McpHttpResponse.Json(
            body = McpJson.encodeToString(JsonElement.serializer(), jsonRpcError(id, code, message)),
            status = status,
        )

    private data class ToolCallOutcome(val text: String, val isError: Boolean) {
        fun toMcpResult(): JsonObject = buildJsonObject {
            putJsonArray("content") {
                add(
                    buildJsonObject {
                        put("type", "text")
                        put("text", text)
                    },
                )
            }
            put("isError", isError)
        }

        companion object {
            fun ok(json: JsonElement): ToolCallOutcome = ToolCallOutcome(
                text = McpJson.encodeToString(JsonElement.serializer(), json),
                isError = false,
            )

            fun error(message: String): ToolCallOutcome = ToolCallOutcome(text = message, isError = true)
        }
    }

    private fun JsonElement.jsonPrimitiveOrNull(): JsonPrimitive? = this as? JsonPrimitive
    private fun JsonObject.string(key: String): String? = this[key]?.jsonPrimitiveOrNull()?.contentOrNull
    private fun JsonObject.bool(key: String): Boolean? = this[key]?.jsonPrimitiveOrNull()?.booleanOrNull
    private fun JsonObject.int(key: String): Int? = this[key]?.jsonPrimitiveOrNull()?.intOrNull
    private fun JsonObject.long(key: String): Long? = this[key]?.jsonPrimitiveOrNull()?.longOrNull
    private fun JsonObject.double(key: String): Double? = this[key]?.jsonPrimitiveOrNull()?.doubleOrNull
    private fun JsonObject.stringList(key: String): List<String>? {
        val arr = this[key] as? JsonArray ?: return null
        val out = ArrayList<String>(arr.size)
        for (el in arr) {
            val s = el.jsonPrimitiveOrNull()?.takeIf { it.isString }?.contentOrNull ?: return null
            out.add(s)
        }
        return out
    }

    internal companion object {
        private val McpJson: Json = Json {
            encodeDefaults = true
            explicitNulls = true
            ignoreUnknownKeys = true
        }

        const val JSON_RPC_VERSION = "2.0"
        const val DEFAULT_PROTOCOL_VERSION = "2025-03-26"
        val SUPPORTED_PROTOCOL_VERSIONS = setOf("2025-06-18", "2025-03-26", "2024-11-05")
        const val MCP_SERVER_VERSION = "1.0.0"
        const val MAX_QUEUE_PREVIEW = 30

        const val ERR_PARSE = -32700
        const val ERR_INVALID_REQUEST = -32600
        const val ERR_METHOD_NOT_FOUND = -32601
        const val ERR_INVALID_PARAMS = -32602

        const val TOOL_GET_PLAYBACK_STATE = "get_playback_state"
        const val TOOL_GET_CURRENT_LYRICS = "get_current_lyrics"
        const val TOOL_SEARCH_MUSIC = "search_music"
        const val TOOL_GET_TRACK_DETAIL = "get_track_detail"
        const val TOOL_LIST_PROVIDERS = "list_providers"
        const val TOOL_CONTROL_PLAYBACK = "control_playback"
        const val TOOL_PLAY_TRACKS = "play_tracks"
        const val TOOL_ADD_TO_QUEUE = "add_to_queue"
        const val TOOL_ADD_NEXT_TO_QUEUE = "add_next_to_queue"
        const val TOOL_SEEK_TO = "seek_to"
        const val TOOL_SET_VOLUME = "set_volume"
        const val TOOL_SET_PLAYBACK_MODE = "set_playback_mode"
        const val TOOL_PLAY_AT_INDEX = "play_at_index"
    }
}
