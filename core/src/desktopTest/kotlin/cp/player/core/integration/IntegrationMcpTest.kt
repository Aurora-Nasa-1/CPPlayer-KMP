package cp.player.core.integration

import cp.player.core.BackendResult
import cp.player.core.control.LocalServer
import cp.player.core.control.LocalServerConfig
import cp.player.core.control.createLocalServer
import cp.player.core.music.MusicResult
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.SearchResult
import cp.player.core.music.SongUrl
import cp.player.core.music.TrackSummary
import cp.player.core.music.UnifiedMusicSource
import cp.player.core.playback.PlaybackUiState
import cp.player.core.playback.QueueItem
import cp.player.core.playback.RepeatMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * MCP Streamable HTTP 端到端测试（启动真实 Ktor CIO 服务）。
 */
class IntegrationMcpTest {

    private var server: LocalServer? = null

    @Volatile
    private var liveConfig: LocalServerConfig = LocalServerConfig()

    private val livePlayback = MutableStateFlow(
        PlaybackUiState(
            currentTrack = sampleTrack("netease://song/1", "晴天"),
            currentIndex = 0,
            queue = listOf(
                QueueItem(mediaId = "netease://song/1", title = "晴天", artist = "周杰伦", album = "叶惠美", coverUrl = null, durationMs = 269_000L),
                QueueItem(mediaId = "netease://song/2", title = "七里香", artist = "周杰伦", album = "七里香", coverUrl = null, durationMs = 299_000L),
            ),
            isPlaying = false,
            positionMs = 10_000L,
            durationMs = 269_000L,
            volume = 0.8f,
        ),
    )

    private val controlCalls = mutableListOf<String>()

    private val recordingControl = object : IntegrationPlaybackControl {
        override suspend fun play() {
            controlCalls += "play"
            livePlayback.value = livePlayback.value.copy(isPlaying = true)
        }

        override suspend fun pause() {
            controlCalls += "pause"
            livePlayback.value = livePlayback.value.copy(isPlaying = false)
        }

        override suspend fun next() {
            controlCalls += "next"
            livePlayback.value = livePlayback.value.copy(currentIndex = 1)
        }

        override suspend fun previous() {
            controlCalls += "previous"
            livePlayback.value = livePlayback.value.copy(currentIndex = 0)
        }

        override suspend fun playQueue(mediaIds: List<String>, startIndex: Int) {
            controlCalls += "playQueue:${mediaIds.joinToString(",")}:$startIndex"
            livePlayback.value = livePlayback.value.copy(
                queue = mediaIds.map { QueueItem(mediaId = it, title = it, artist = "测试", album = null, coverUrl = null, durationMs = 0L) },
                currentIndex = startIndex,
                isPlaying = true,
            )
        }

        override suspend fun addToQueue(mediaId: String) {
            controlCalls += "addToQueue:$mediaId"
            livePlayback.value = livePlayback.value.copy(
                queue = livePlayback.value.queue + QueueItem(mediaId = mediaId, title = mediaId, artist = "测试", album = null, coverUrl = null, durationMs = 0L),
            )
        }

        override suspend fun addNextToQueue(mediaId: String) {
            controlCalls += "addNextToQueue:$mediaId"
        }

        override suspend fun seekTo(positionMs: Long) {
            controlCalls += "seekTo:$positionMs"
            livePlayback.value = livePlayback.value.copy(positionMs = positionMs)
        }

        override suspend fun setVolume(volume: Float) {
            controlCalls += "setVolume:$volume"
            livePlayback.value = livePlayback.value.copy(volume = volume)
        }

        override suspend fun setRepeatMode(mode: RepeatMode) {
            controlCalls += "setRepeatMode:${mode.name}"
            livePlayback.value = livePlayback.value.copy(repeatMode = mode)
        }

        override suspend fun setShuffle(enabled: Boolean) {
            controlCalls += "setShuffle:$enabled"
            livePlayback.value = livePlayback.value.copy(shuffleEnabled = enabled)
        }

        override suspend fun playAt(index: Int) {
            controlCalls += "playAt:$index"
            livePlayback.value = livePlayback.value.copy(currentIndex = index, isPlaying = true)
        }
    }

    @AfterTest
    fun tearDown() {
        server?.stop()
    }

    @Test
    fun `MCP 未开启时返回 403 且运行期开启无需重启端口`() {
        val port = start(exposeMcp = false, exposeDataApi = true)
        val url = "http://127.0.0.1:$port/mcp"
        val initBody = """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26"}}"""

        val denied = request("POST", url, body = initBody, bearer = "Bearer secret")
        assertEquals(403, denied.code, "MCP 未开启应返回 403: ${denied.body}")
        assertTrue(denied.body.contains("face_disabled"), denied.body)

        // 数据面未受影响
        assertEquals(200, request("GET", "http://127.0.0.1:$port/api/v1/meta", bearer = "Bearer secret").code)

        // 动态开启 MCP，无需重建服务
        liveConfig = liveConfig.copy(exposeMcp = true, exposeDataApi = false)
        val ok = request("POST", url, body = initBody, bearer = "Bearer secret")
        assertEquals(200, ok.code, "动态开启后应立即 200: ${ok.body}")
        assertTrue(ok.body.contains("\"protocolVersion\":\"2025-03-26\""), ok.body)
        assertTrue(ok.body.contains("\"name\":\"CPPlayer\""), ok.body)
    }

    @Test
    fun `GET 与 DELETE 返回 405 且通知返回 202`() {
        val port = start(exposeMcp = true)
        val url = "http://127.0.0.1:$port/mcp"

        val getRes = request("GET", url, bearer = "Bearer secret")
        assertEquals(405, getRes.code, getRes.body)
        assertEquals("POST, OPTIONS", getRes.allowHeader)

        val delRes = request("DELETE", url, bearer = "Bearer secret")
        assertEquals(405, delRes.code, delRes.body)

        val notifRes = request(
            "POST",
            url,
            body = """{"jsonrpc":"2.0","method":"notifications/initialized"}""",
            bearer = "Bearer secret",
        )
        assertEquals(202, notifRes.code, "通知应返回 202 Accepted")
    }

    @Test
    fun `tools list 包含全部只读与播控工具`() {
        val port = start(exposeMcp = true)
        val res = request(
            "POST",
            "http://127.0.0.1:$port/mcp",
            body = """{"jsonrpc":"2.0","id":2,"method":"tools/list"}""",
            bearer = "Bearer secret",
        )
        assertEquals(200, res.code, res.body)
        val root = IntegrationJson.parseToJsonElement(res.body).jsonObject
        val tools = root["result"]!!.jsonObject["tools"]!!.jsonArray
        val names = tools.map { it.jsonObject["name"]!!.jsonPrimitive.content }.toSet()
        assertTrue(
            names.containsAll(
                listOf(
                    "get_playback_state",
                    "get_current_lyrics",
                    "search_music",
                    "get_track_detail",
                    "list_providers",
                    "control_playback",
                    "play_tracks",
                    "add_to_queue",
                    "add_next_to_queue",
                    "seek_to",
                    "set_volume",
                    "set_playback_mode",
                    "play_at_index",
                ),
            ),
            "实际工具清单: $names",
        )
    }

    @Test
    fun `未开放远程播控时读工具可用而写工具被拒绝且不触碰控制器`() {
        val port = start(exposeMcp = true, allowRemoteControl = false)
        val url = "http://127.0.0.1:$port/mcp"

        val stateRes = callTool(url, "get_playback_state")
        assertFalse(stateRes["isError"]!!.jsonPrimitive.boolean, stateRes.toString())
        val stateText = stateRes["content"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
        assertTrue(stateText.contains("\"remoteControlEnabled\":false"), stateText)
        assertTrue(stateText.contains("\"name\":\"晴天\""), stateText)

        val searchRes = callTool(url, "search_music", """{"keywords":"周杰伦","type":"song","limit":5}""")
        assertFalse(searchRes["isError"]!!.jsonPrimitive.boolean, searchRes.toString())
        val searchText = searchRes["content"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
        assertTrue(searchText.contains("netease://song/1"), searchText)
        assertFalse(searchText.contains("cookie", ignoreCase = true), "不应泄漏 cookie: $searchText")

        val playRes = callTool(url, "control_playback", """{"action":"play"}""")
        assertTrue(playRes["isError"]!!.jsonPrimitive.boolean, "写工具应返回 isError=true: $playRes")
        assertEquals(emptyList(), controlCalls, "被拒写工具不能调用控制器")
    }

    @Test
    fun `开放远程播控后 MCP 可执行播放 跳转 音量 模式与队列控制`() {
        val port = start(exposeMcp = true, allowRemoteControl = true)
        val url = "http://127.0.0.1:$port/mcp"

        assertFalse(callTool(url, "control_playback", """{"action":"play"}""")["isError"]!!.jsonPrimitive.boolean)
        assertFalse(callTool(url, "control_playback", """{"action":"toggle"}""")["isError"]!!.jsonPrimitive.boolean)
        assertFalse(callTool(url, "seek_to", """{"positionMs":45000}""")["isError"]!!.jsonPrimitive.boolean)
        assertFalse(callTool(url, "set_volume", """{"volume":0.5}""")["isError"]!!.jsonPrimitive.boolean)
        assertFalse(callTool(url, "set_playback_mode", """{"repeatMode":"ALL","shuffle":true}""")["isError"]!!.jsonPrimitive.boolean)
        assertFalse(callTool(url, "play_at_index", """{"index":1}""")["isError"]!!.jsonPrimitive.boolean)
        assertFalse(callTool(url, "play_tracks", """{"mediaIds":["netease://song/9"],"startIndex":0}""")["isError"]!!.jsonPrimitive.boolean)

        assertEquals(
            listOf(
                "play",
                "pause",
                "seekTo:45000",
                "setVolume:0.5",
                "setRepeatMode:ALL",
                "setShuffle:true",
                "playAt:1",
                "playQueue:netease://song/9:0",
            ),
            controlCalls,
        )
    }

    @Test
    fun `批处理与错误码符合 JSON-RPC 2_0 规范`() {
        val port = start(exposeMcp = true)
        val url = "http://127.0.0.1:$port/mcp"

        val batch = request(
            "POST",
            url,
            body = """[
                {"jsonrpc":"2.0","id":1,"method":"ping"},
                {"jsonrpc":"2.0","method":"notifications/initialized"},
                {"jsonrpc":"2.0","id":2,"method":"unknown/method"},
                {"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"no_such_tool","arguments":{}}}
            ]""",
            bearer = "Bearer secret",
        )
        assertEquals(200, batch.code, batch.body)
        val arr = IntegrationJson.parseToJsonElement(batch.body) as JsonArray
        assertEquals(3, arr.size, "通知不应产生响应项: $arr")
        assertEquals(1, arr[0].jsonObject["id"]!!.jsonPrimitive.int)
        assertEquals(-32601, arr[1].jsonObject["error"]!!.jsonObject["code"]!!.jsonPrimitive.int)
        assertEquals(-32602, arr[2].jsonObject["error"]!!.jsonObject["code"]!!.jsonPrimitive.int)

        val badJson = request("POST", url, body = "{bad json", bearer = "Bearer secret")
        assertEquals(400, badJson.code, badJson.body)
        assertTrue(badJson.body.contains("-32700"), badJson.body)
    }

    // ============ 脚手架 ============

    private fun callTool(url: String, name: String, argsJson: String = "{}"): JsonObject {
        val body = """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"$name","arguments":$argsJson}}"""
        val res = request("POST", url, body = body, bearer = "Bearer secret")
        assertEquals(200, res.code, res.body)
        return IntegrationJson.parseToJsonElement(res.body).jsonObject["result"]!!.jsonObject
    }

    private fun start(
        exposeMcp: Boolean,
        exposeDataApi: Boolean = false,
        allowRemoteControl: Boolean = false,
    ): Int {
        val port = findFreePort()
        liveConfig = LocalServerConfig(
            enabled = true,
            bindAddress = LocalServerConfig.BIND_LOOPBACK,
            streamPort = port,
            accessToken = "secret",
            exposeStream = true,
            exposeDataApi = exposeDataApi,
            allowRemoteControl = allowRemoteControl,
            exposeMcp = exposeMcp,
        )
        val service = IntegrationService(
            source = { FakeSource },
            playbackState = { livePlayback },
            playbackControl = { recordingControl },
            controlDispatcher = Dispatchers.Unconfined,
            availableProviders = {
                listOf(IntegrationProviderInfo("netease", "Netease", "1.0.0", "SCRIPT"))
            },
            activeProviderId = { "netease" },
            loggedIn = { true },
            config = { liveConfig },
        )
        val srv = createLocalServer(
            config = liveConfig,
            integration = createIntegrationRoutes(service),
            activeConfig = { liveConfig },
            resolveStreamUrl = { null },
        )
        server = srv
        srv.start()
        return port
    }

    private data class HttpRes(val code: Int, val body: String, val allowHeader: String?)

    private fun request(method: String, url: String, body: String? = null, bearer: String? = null): HttpRes {
        val conn = (java.net.URI(url).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 5_000
            readTimeout = 5_000
            if (bearer != null) setRequestProperty("Authorization", bearer)
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
        }
        try {
            if (body != null) {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..399) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            return HttpRes(code = code, body = text, allowHeader = conn.getHeaderField("Allow"))
        } finally {
            conn.disconnect()
        }
    }

    private fun findFreePort(): Int = java.net.ServerSocket(0).use { it.localPort }

    private fun sampleTrack(id: String, name: String) = TrackSummary(
        id = id,
        name = name,
        artist = "周杰伦",
        album = "叶惠美",
        coverUrl = "https://example.com/cover.jpg",
        durationMs = 269_000L,
    )

    private object FakeSource : UnifiedMusicSource {
        override suspend fun getTrackDetail(mediaId: String): MusicResult<TrackSummary> =
            BackendResult.Success(
                TrackSummary(
                    id = mediaId,
                    name = "晴天",
                    artist = "周杰伦",
                    album = "叶惠美",
                    coverUrl = "https://example.com/cover.jpg",
                    durationMs = 269_000L,
                ),
            )

        override suspend fun getTrackDetails(mediaIds: List<String>): MusicResult<List<TrackSummary>> =
            BackendResult.Success(mediaIds.map { (getTrackDetail(it) as BackendResult.Success).data })

        override suspend fun getSongUrl(mediaId: String, level: String): MusicResult<SongUrl> =
            BackendResult.Error("not used")

        override suspend fun search(keywords: String, type: Int, providers: List<String>?): MusicResult<SearchResult> =
            BackendResult.Success(
                SearchResult(
                    songs = listOf(
                        TrackSummary(
                            id = "netease://song/1",
                            name = "晴天",
                            artist = "周杰伦",
                            album = "叶惠美",
                            coverUrl = "https://example.com/cover.jpg",
                            durationMs = 269_000L,
                        ),
                    ),
                    playlists = emptyList(),
                    artists = emptyList(),
                ),
            )

        override suspend fun getUserPlaylists(providerId: String, uid: Long): MusicResult<List<PlaylistSummary>> =
            BackendResult.Success(emptyList())
    }
}
