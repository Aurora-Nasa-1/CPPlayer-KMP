package cp.player.core.recognition

import cp.player.core.util.createHttpClient
import cp.player.core.util.defaultJson
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * 网易云听歌识曲 HTTP 客户端。
 *
 * 直接移植自 `reference/netease-module-rust/src/api/audio_match.rs`（并保留 `cria` 版本的状态码检查与 client 复用）：
 * `GET https://interface.music.163.com/api/music/audio/match`
 *   - `sessionId=0123456789abcdef`
 *   - `algorithmCode=shazam_v2`
 *   - `duration=<录音秒数>`
 *   - `rawdata=<audioFP>`
 *   - `times=1`
 *   - `decrypt=1`
 */
class NeteaseAudioMatchClient(
    private val endpoint: String = DEFAULT_ENDPOINT,
    private val httpClient: HttpClient? = null,
) {
    private val client: HttpClient by lazy { httpClient ?: createHttpClient() }

    /**
     * 使用预先计算好的 `audioFP` 音频指纹查询网易云听歌识曲接口。
     *
     * @param audioFp 原始 `shazam_v2` 指纹字符串（内部通过 Ktor 自动 URL 编码）。
     * @param durationSec 对应录音片段的时长（秒）。
     * @param times 重试/尝试次序参数，默认 `1`。
     */
    suspend fun matchByFingerprint(
        audioFp: String,
        durationSec: Float,
        times: Int = 1,
    ): AudioRecognitionResult {
        val trimmedFp = audioFp.trim()
        if (trimmedFp.isEmpty()) {
            return AudioRecognitionResult.Error("音频指纹（audioFP）不能为空")
        }
        val durationParam = formatDurationParam(durationSec)

        return try {
            val response = client.get(endpoint) {
                parameter("sessionId", DEFAULT_SESSION_ID)
                parameter("algorithmCode", DEFAULT_ALGORITHM_CODE)
                parameter("duration", durationParam)
                parameter("rawdata", trimmedFp)
                parameter("times", times)
                parameter("decrypt", 1)
            }
            val rawBody = response.bodyAsText()
            if (!response.status.isSuccess()) {
                return AudioRecognitionResult.Error(
                    message = "识曲请求失败（HTTP ${response.status.value}）",
                    httpStatus = response.status.value,
                )
            }
            parseMatchResponse(rawBody)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AudioRecognitionResult.Error(e.message ?: "网络请求失败")
        }
    }

    /**
     * 解析 `/api/music/audio/match` 的 JSON 响应。
     */
    internal fun parseMatchResponse(rawJson: String): AudioRecognitionResult {
        val root = runCatching { defaultJson.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return AudioRecognitionResult.Error("响应 JSON 解析失败")

        val code = root["code"]?.jsonPrimitive?.longOrNull
        if (code != null && code != 200L) {
            val msg = root["message"]?.jsonPrimitive?.content
                ?: root["msg"]?.jsonPrimitive?.content
                ?: "接口返回错误码 $code"
            return AudioRecognitionResult.Error(msg, httpStatus = code.toInt())
        }

        val dataObj = root["data"] as? JsonObject ?: return AudioRecognitionResult.NoMatch
        val candidates = (dataObj["result"] as? JsonArray)
            ?: (dataObj["matches"] as? JsonArray)
            ?: return AudioRecognitionResult.NoMatch

        val matches = candidates.mapNotNull(::parseCandidate)
        return if (matches.isEmpty()) {
            AudioRecognitionResult.NoMatch
        } else {
            AudioRecognitionResult.Matched(matches)
        }
    }

    private fun parseCandidate(element: JsonElement): RecognizedSongMatch? {
        val obj = element as? JsonObject ?: return null
        val songObj = (obj["song"] as? JsonObject) ?: obj

        val songId = songObj["id"]?.jsonPrimitive?.longOrNull
            ?: obj["songId"]?.jsonPrimitive?.longOrNull
            ?: return null
        val title = songObj["name"]?.jsonPrimitive?.content
            ?: obj["songName"]?.jsonPrimitive?.content
            ?: return null

        val artistText = parseArtists(songObj["artists"] ?: songObj["ar"] ?: obj["artists"])
        val albumObj = (songObj["album"] as? JsonObject) ?: (songObj["al"] as? JsonObject)
        val albumName = albumObj?.get("name")?.jsonPrimitive?.content
            ?: obj["albumName"]?.jsonPrimitive?.content
            ?: ""
        val coverUrl = albumObj?.get("picUrl")?.jsonPrimitive?.content
            ?: albumObj?.get("blurPicUrl")?.jsonPrimitive?.content
            ?: songObj["picUrl"]?.jsonPrimitive?.content
            ?: obj["picUrl"]?.jsonPrimitive?.content
        val durationMs = songObj["duration"]?.jsonPrimitive?.longOrNull
            ?: songObj["dt"]?.jsonPrimitive?.longOrNull
            ?: 0L
        val startTimeMs = obj["startTime"]?.jsonPrimitive?.longOrNull ?: 0L
        val score = obj["score"]?.jsonPrimitive?.doubleOrNull

        return RecognizedSongMatch(
            songId = songId,
            title = title,
            artist = artistText,
            album = albumName,
            coverUrl = coverUrl,
            durationMs = durationMs,
            startTimeMs = startTimeMs,
            score = score,
        )
    }

    private fun parseArtists(element: JsonElement?): String {
        if (element == null) return ""
        return when (element) {
            is JsonArray -> element.mapNotNull { item ->
                (item as? JsonObject)?.get("name")?.jsonPrimitive?.content
                    ?: runCatching { item.jsonPrimitive.content }.getOrNull()
            }.filter { it.isNotBlank() }.joinToString(" / ")
            else -> runCatching { element.jsonPrimitive.content }.getOrDefault("")
        }
    }

    private fun formatDurationParam(durationSec: Float): String {
        val safe = durationSec.coerceAtLeast(0f)
        val intPart = safe.toInt()
        return if (safe == intPart.toFloat()) intPart.toString() else safe.toString()
    }

    companion object {
        const val DEFAULT_ENDPOINT = "https://interface.music.163.com/api/music/audio/match"
        const val DEFAULT_SESSION_ID = "0123456789abcdef"
        const val DEFAULT_ALGORITHM_CODE = "shazam_v2"
        const val TARGET_SAMPLE_RATE_HZ = 8_000
    }
}
