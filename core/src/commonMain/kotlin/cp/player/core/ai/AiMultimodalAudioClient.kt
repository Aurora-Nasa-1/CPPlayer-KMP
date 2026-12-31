package cp.player.core.ai

import io.ktor.client.plugins.timeout
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 多模态音频输入请求与流式 Base64 JSON 模板拼接实现（从 [AiConfigManager] 拆出）。
 */
internal suspend fun AiConfigManager.sendMultimodalAudioRequest(
    prompt: String,
    systemPrompt: String?,
    audioBytes: ByteArray?,
    audioFilePath: String?,
    audioByteCount: Long,
    audioFormat: String,
    modelOverride: String?,
    temperatureOverride: Float?,
    jsonMode: Boolean,
    timeoutMs: Long,
    config: AiConfig,
): Result<String> = runCatching {
    require(config.hasValidCredentials()) { "请先在 AI 设置中配置接口与 API Key" }
    require(!config.isClaudeNative()) {
        "Claude (Anthropic Messages) 端点暂不支持直接输入音频，请在逐字歌词对齐中使用支持音频的模型（如 Gemini 或 GPT-4o Audio）"
    }
    require(audioByteCount > 0L) { "音频数据为空" }
    guardBudget(config)
    val effectiveModel = modelOverride?.trim()?.ifEmpty { null } ?: config.model.trim()
    require(effectiveModel.isNotEmpty()) { "请先配置有效的模型标识" }
    val temperature = (temperatureOverride ?: config.temperature).coerceIn(0f, 1f)
    val normalizedFormat = normalizeAudioFormatValue(audioFormat)
    val base = config.normalizedBaseUri()
    val sentinel = findUniqueSentinel(prompt, systemPrompt)

    if (config.isGeminiNative()) {
        val url = "$base/models/$effectiveModel:generateContent"
        val template = buildGeminiNativeAudioPayloadJson(
            prompt = prompt,
            systemPrompt = systemPrompt,
            audioBase64 = sentinel,
            mimeType = audioMimeTypeOf(normalizedFormat),
            temperature = temperature,
            jsonMode = jsonMode,
        ).toString()
        val (prefixBytes, suffixBytes) = splitPayloadAroundSentinel(template, sentinel)
        val response = httpClient.post(url) {
            aiAuth(config.apiKey, gemini = true)
            setBody(
                createStreamingJsonAudioContent(
                    prefixBytes = prefixBytes,
                    suffixBytes = suffixBytes,
                    audioBytes = audioBytes,
                    audioFilePath = audioFilePath,
                    audioByteCount = audioByteCount,
                ),
            )
            timeout {
                requestTimeoutMillis = timeoutMs
                connectTimeoutMillis = 15_000
                socketTimeoutMillis = timeoutMs
            }
        }
        val bodyText = response.bodyAsText()
        if (!response.status.isSuccess()) {
            throw aiHttpError(response.status.value, bodyText, response.headers["Retry-After"])
        }
        extractGeminiNativeText(bodyText).also { recordUsage("逐字对齐", bodyText, arrayOf(prompt, it)) }
    } else {
        val chatUrl = "$base/chat/completions"

        suspend fun postOpenAi(withResponseFormat: Boolean): HttpResponse {
            val template = buildOpenAiMultimodalAudioPayloadJson(
                model = effectiveModel,
                prompt = prompt,
                systemPrompt = systemPrompt,
                audioBase64 = sentinel,
                audioFormat = normalizedFormat,
                temperature = temperature,
                jsonMode = withResponseFormat,
            ).toString()
            val (prefixBytes, suffixBytes) = splitPayloadAroundSentinel(template, sentinel)
            return httpClient.post(chatUrl) {
                if (config.apiKey.isNotBlank()) {
                    aiAuth(config.apiKey)
                }
                setBody(
                    createStreamingJsonAudioContent(
                        prefixBytes = prefixBytes,
                        suffixBytes = suffixBytes,
                        audioBytes = audioBytes,
                        audioFilePath = audioFilePath,
                        audioByteCount = audioByteCount,
                    ),
                )
                timeout {
                    requestTimeoutMillis = timeoutMs
                    connectTimeoutMillis = 15_000
                    socketTimeoutMillis = timeoutMs
                }
            }
        }

        var response = postOpenAi(withResponseFormat = jsonMode)
        var bodyText = response.bodyAsText()
        // 部分第三方代理或旧版 audio 模型不支持 response_format=json_object，遇 400/422 自动回退一次
        if (jsonMode && (response.status == HttpStatusCode.BadRequest || response.status == HttpStatusCode.UnprocessableEntity)) {
            response = postOpenAi(withResponseFormat = false)
            bodyText = response.bodyAsText()
        }
        if (!response.status.isSuccess()) {
            throw aiHttpError(response.status.value, bodyText, response.headers["Retry-After"])
        }
        extractOpenAiChatText(bodyText).also { recordUsage("逐字对齐", bodyText, arrayOf(prompt, it)) }
    }
}

private fun findUniqueSentinel(prompt: String, systemPrompt: String?): String {
    var idx = 0
    while (true) {
        val candidate = "__CP_AUDIO_B64_SLOT_${idx}__"
        if (!prompt.contains(candidate) && (systemPrompt == null || !systemPrompt.contains(candidate))) {
            return candidate
        }
        idx++
    }
}

private fun splitPayloadAroundSentinel(template: String, sentinel: String): Pair<ByteArray, ByteArray> {
    val pos = template.indexOf(sentinel)
    require(pos >= 0) { "无法构造流式音频 JSON 模板" }
    val prefix = template.substring(0, pos).encodeToByteArray()
    val suffix = template.substring(pos + sentinel.length).encodeToByteArray()
    return prefix to suffix
}

internal fun buildOpenAiMultimodalAudioPayloadJson(
    model: String,
    prompt: String,
    systemPrompt: String?,
    audioBase64: String,
    audioFormat: String,
    temperature: Float,
    jsonMode: Boolean = false,
): JsonObject = buildJsonObject {
    put("model", model)
    put("stream", false)
    put("temperature", temperature)
    if (jsonMode) {
        put("response_format", buildJsonObject {
            put("type", "json_object")
        })
    }
    put("messages", buildJsonArray {
        if (!systemPrompt.isNullOrBlank()) {
            add(buildJsonObject {
                put("role", "system")
                put("content", systemPrompt)
            })
        }
        add(buildJsonObject {
            put("role", "user")
            put("content", buildJsonArray {
                add(buildJsonObject {
                    put("type", "text")
                    put("text", prompt)
                })
                add(buildJsonObject {
                    put("type", "input_audio")
                    put("input_audio", buildJsonObject {
                        put("data", audioBase64)
                        put("format", normalizeAudioFormatValue(audioFormat))
                    })
                })
            })
        })
    })
}

internal fun buildGeminiNativeAudioPayloadJson(
    prompt: String,
    systemPrompt: String?,
    audioBase64: String,
    mimeType: String,
    temperature: Float,
    jsonMode: Boolean,
): JsonObject = buildJsonObject {
    if (!systemPrompt.isNullOrBlank()) {
        put("systemInstruction", buildJsonObject {
            put("parts", buildJsonArray {
                add(buildJsonObject { put("text", systemPrompt) })
            })
        })
    }
    put("contents", buildJsonArray {
        add(buildJsonObject {
            put("role", "user")
            put("parts", buildJsonArray {
                add(buildJsonObject { put("text", prompt) })
                add(buildJsonObject {
                    put("inline_data", buildJsonObject {
                        put("mime_type", mimeType)
                        put("data", audioBase64)
                    })
                })
            })
        })
    })
    put("generationConfig", buildJsonObject {
        put("temperature", temperature)
        if (jsonMode) {
            put("responseMimeType", "application/json")
        }
    })
}

internal fun normalizeAudioFormatValue(format: String): String = when (format.trim().lowercase().removePrefix(".")) {
    "mpeg", "mp3" -> "mp3"
    "wave", "wav" -> "wav"
    "flac" -> "flac"
    "ogg", "opus" -> "ogg"
    "aac", "adts" -> "aac"
    "m4a", "mp4" -> "m4a"
    else -> "mp3"
}

private fun audioMimeTypeOf(format: String): String = when (normalizeAudioFormatValue(format)) {
    "wav" -> "audio/wav"
    "flac" -> "audio/flac"
    "ogg" -> "audio/ogg"
    "aac" -> "audio/aac"
    "m4a" -> "audio/mp4"
    else -> "audio/mpeg"
}
