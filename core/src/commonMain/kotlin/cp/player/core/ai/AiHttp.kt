package cp.player.core.ai

import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.random.Random

/** AI 请求失败的归类，供 UI 展示可操作的本地化文案并决定是否重试。 */
enum class AiErrorKind(val retryable: Boolean) {
    /** Key 缺失 / 无效 / 无权限（401、403） */
    AUTH(false),

    /** 被限流（429，可退避重试） */
    RATE_LIMIT(true),

    /** 额度耗尽 / 欠费（402、429+quota），重试无意义 */
    QUOTA(false),

    /** 连接 / 超时等网络问题 */
    NETWORK(true),

    /** 服务端 5xx */
    SERVER(true),

    /** 请求参数或模型不被支持（400、404、422 等） */
    BAD_REQUEST(false),

    /** 响应格式不符合预期 */
    BAD_RESPONSE(false),
}

/**
 * 统一的 AI 请求异常。
 *
 * [message] 即面向用户的可操作文案（不含 Key 与完整响应体）；原始响应片段在 [detail]，仅进调试日志。
 */
class AiException(
    val kind: AiErrorKind,
    val httpStatus: Int? = null,
    userMessage: String,
    val detail: String = "",
    val retryAfterMs: Long? = null,
    cause: Throwable? = null,
) : Exception(userMessage, cause)

/** 把 HTTP 失败响应归类为 [AiException]。[retryAfter] 为响应头 `Retry-After` 原值。 */
fun aiHttpError(status: Int, body: String, retryAfter: String? = null): AiException {
    val lower = body.lowercase()
    val snippet = redactSecrets(body.take(300))
    val retryMs = retryAfter?.trim()?.toLongOrNull()?.let { it * 1000L }
    return when {
        status == 401 || status == 403 ->
            AiException(AiErrorKind.AUTH, status, "认证失败(HTTP $status)：请检查 API Key 是否正确、是否有权限使用该模型", snippet)

        status == 402 || (status == 429 && (
            "insufficient_quota" in lower || "quota" in lower && "exceed" in lower || "billing" in lower
            )) ->
            AiException(AiErrorKind.QUOTA, status, "额度不足或账单异常(HTTP $status)：请检查服务商账户余额与配额", snippet)

        status == 429 ->
            AiException(AiErrorKind.RATE_LIMIT, status, "请求过于频繁(HTTP 429)：已被服务商限流，请稍后再试", snippet, retryMs)

        status in 500..599 ->
            AiException(AiErrorKind.SERVER, status, "服务商暂时不可用(HTTP $status)，请稍后再试", snippet, retryMs)

        status == 404 ->
            AiException(AiErrorKind.BAD_REQUEST, status, "接口或模型不存在(HTTP 404)：请检查 Base URI 与模型名", snippet)

        else ->
            AiException(AiErrorKind.BAD_REQUEST, status, "请求被拒绝(HTTP $status)：${snippet.take(120)}", snippet)
    }
}

/** 把任意异常转成 [AiException]（网络类按 NETWORK 归类）。 */
fun Throwable.toAiException(): AiException = when (this) {
    is AiException -> this
    is IllegalArgumentException, is IllegalStateException ->
        AiException(AiErrorKind.BAD_RESPONSE, null, message ?: "AI 请求失败", cause = this)

    else -> AiException(
        AiErrorKind.NETWORK, null,
        "网络连接失败或超时，请检查网络与 Base URI",
        detail = redactSecrets(message.orEmpty()),
        cause = this,
    )
}

/**
 * 带指数退避的重试：仅对 [AiErrorKind.retryable] 的错误重试（429 / 5xx / 网络），
 * 优先遵循 `Retry-After`（上限 [MAX_BACKOFF_MS]）。协程取消会原样抛出。
 */
suspend fun <T> aiRetry(maxAttempts: Int = 3, block: suspend () -> T): T {
    var attempt = 0
    while (true) {
        try {
            return block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // require / check 失败（本地参数问题）不重试也不包装，保持原有报错
            if (e is IllegalArgumentException || e is IllegalStateException) throw e
            val ai = e.toAiException()
            attempt++
            if (!ai.kind.retryable || attempt >= maxAttempts) throw ai
            val backoff = (600L shl (attempt - 1)) + Random.nextLong(0L, 300L)
            delay((ai.retryAfterMs ?: backoff).coerceIn(300L, MAX_BACKOFF_MS))
        }
    }
}

private const val MAX_BACKOFF_MS = 15_000L

/** Anthropic Claude Messages API 默认版本号。 */
const val ANTHROPIC_API_VERSION = "2023-06-01"

/**
 * 统一注入鉴权：Gemini 原生走 `x-goog-api-key` 请求头（避免 Key 出现在 URL/日志里），
 * 其余走 `Authorization: Bearer`。Key 为空则不加。
 */
fun HttpRequestBuilder.aiAuth(apiKey: String, gemini: Boolean = false) {
    val key = apiKey.trim()
    if (key.isEmpty()) return
    if (gemini) header("x-goog-api-key", key) else header("Authorization", "Bearer $key")
}

/**
 * 为 Anthropic Claude 原生 Messages API 注入请求头（`x-api-key` + `anthropic-version` + 可选 beta 特性）。
 */
fun HttpRequestBuilder.aiAnthropicAuth(
    apiKey: String,
    version: String = ANTHROPIC_API_VERSION,
    betaFeatures: List<String> = emptyList(),
) {
    val key = apiKey.trim()
    if (key.isNotEmpty()) {
        header("x-api-key", key)
    }
    header("anthropic-version", version)
    if (betaFeatures.isNotEmpty()) {
        header("anthropic-beta", betaFeatures.joinToString(","))
    }
}

/** 根据供应商与 Base URI 推断默认协议格式。 */
fun inferApiFormat(provider: AiProviderType, normalizedBaseUri: String): AiApiFormat {
    val clean = normalizedBaseUri.trim().trimEnd('/').lowercase()
    if (provider == AiProviderType.CLAUDE) return AiApiFormat.ANTHROPIC
    if (clean.contains("api.anthropic.com") || clean.endsWith("/anthropic") || clean.contains("/anthropic/")) {
        return AiApiFormat.ANTHROPIC
    }
    if (!clean.endsWith("/openai") && (provider == AiProviderType.GEMINI || clean.contains("generativelanguage.googleapis.com"))) {
        return AiApiFormat.GEMINI_NATIVE
    }
    return AiApiFormat.OPENAI
}

/** 规范化 Anthropic Messages API 的基础路径（去除末尾 `/messages` 与多余斜杠）。 */
fun anthropicBaseRoot(baseUri: String): String {
    var clean = baseUri.trim().trimEnd('/')
    if (clean.endsWith("/messages", ignoreCase = true)) {
        clean = clean.dropLast("/messages".length).trimEnd('/')
    }
    return clean
}

/** 由用户填写的 Base URI 生成 Anthropic `POST .../v1/messages` 地址（兼容带或不带 `/v1`）。 */
fun anthropicMessagesUrl(baseUri: String): String {
    val root = anthropicBaseRoot(baseUri)
    return if (root.endsWith("/v1", ignoreCase = true)) {
        "$root/messages"
    } else {
        "$root/v1/messages"
    }
}

/** 由用户填写的 Base URI 生成 Anthropic `GET .../v1/models` 地址（兼容带或不带 `/v1`）。 */
fun anthropicModelsUrl(baseUri: String): String {
    val root = anthropicBaseRoot(baseUri)
    return if (root.endsWith("/v1", ignoreCase = true)) {
        "$root/models"
    } else {
        "$root/v1/models"
    }
}

private val SECRET_PATTERNS = listOf(
    Regex("""(?i)(bearer\s+)[A-Za-z0-9._\-]{8,}"""),
    Regex("""(?i)([?&]key=)[^&\s"']+"""),
    Regex("""\b(sk-[A-Za-z0-9_\-]{6})[A-Za-z0-9_\-]{6,}"""),
    Regex("""\b(AIza[0-9A-Za-z_\-]{4})[0-9A-Za-z_\-]{20,}"""),
)

/** 从文本中抹掉疑似 API Key / Bearer token，用于错误详情与调试日志。 */
fun redactSecrets(text: String): String =
    SECRET_PATTERNS.fold(text) { acc, re -> re.replace(acc) { "${it.groupValues[1]}***" } }
