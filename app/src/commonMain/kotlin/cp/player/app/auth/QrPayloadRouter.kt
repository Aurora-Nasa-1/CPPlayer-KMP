package cp.player.app.auth

import io.ktor.http.Url

/**
 * 「扫别人二维码」的统一内容解析与安全路由结果。
 *
 * 严格区分受信任音源登录码 / 风控验证页 / 未知文本：
 * - 只有命中音源显式声明的 `qrAuthorizeUrlPrefixes`（或经 `qr.scan` 核验并返回 `verifyUrl`）
 *   的 `https://` 地址，才允许在受控授权 WebView 中注入当前已登录会话 Cookie；
 * - 未知域名 / 非 `https://` 内容一律只作文本展示与复制，绝不自动跳转或注入凭证。
 */
sealed interface ParsedQrPayload {
    val raw: String

    /** 音源登录确认二维码（如 `https://music.163.com/login?codekey=<key>`）。 */
    data class ProviderLoginQr(
        override val raw: String,
        val confirmUrl: String,
        val host: String,
        val codekey: String?,
    ) : ParsedQrPayload

    /** 音源风控验证二维码（如 `https://st.music.163.com/encrypt-pages?...`）。 */
    data class ProviderVerifyQr(
        override val raw: String,
        val verifyUrl: String,
        val host: String,
    ) : ParsedQrPayload

    /** 其他命中 `qrAuthorizeUrlPrefixes` 的受信任网页授权链接。 */
    data class TrustedWebUrl(
        override val raw: String,
        val url: String,
        val host: String,
    ) : ParsedQrPayload

    /** 非受信任链接或普通文本：仅展示供复制，不自动打开、不注入 Cookie。 */
    data class Unknown(
        override val raw: String,
        val isUrl: Boolean,
    ) : ParsedQrPayload
}

object QrPayloadRouter {

    private val SAFE_KEY_PATTERN = Regex("[0-9A-Za-z._\\-]{1,256}")

    /** 解析扫码或粘贴的二维码文本。 */
    fun parse(raw: String, authorizeUrlPrefixes: List<String> = emptyList()): ParsedQrPayload {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ParsedQrPayload.Unknown(raw = "", isUrl = false)

        val parsed = runCatching { Url(trimmed) }.getOrNull()
        val isHttps = parsed != null &&
            parsed.protocol.name.equals("https", ignoreCase = true) &&
            parsed.host.isNotBlank() &&
            parsed.user == null &&
            parsed.password == null

        if (!isHttps || parsed == null) {
            return ParsedQrPayload.Unknown(
                raw = trimmed,
                isUrl = trimmed.startsWith("http://", ignoreCase = true),
            )
        }

        val host = parsed.host.lowercase()
        val path = parsed.encodedPath

        // 网易云登录二维码（默认内置，实际 Cookie 注入仍严格受 qrAuthorizeUrlPrefixes 门控）
        if (host == "music.163.com") {
            val codekey = parsed.parameters.getAll("codekey")
                ?.firstOrNull()
                ?.trim()
                ?.takeIf { SAFE_KEY_PATTERN.matches(it) }
            if (codekey != null) {
                return ParsedQrPayload.ProviderLoginQr(
                    raw = trimmed,
                    confirmUrl = "https://music.163.com/login?codekey=$codekey",
                    host = host,
                    codekey = codekey,
                )
            }
        }

        // 网易云风控验证二维码
        if (host == "st.music.163.com" && path.startsWith("/encrypt-pages")) {
            return ParsedQrPayload.ProviderVerifyQr(
                raw = trimmed,
                verifyUrl = trimmed,
                host = host,
            )
        }

        // 其余命中音源声明白名单的受信任 https 授权 URL
        if (isCookieInjectionAllowed(trimmed, authorizeUrlPrefixes)) {
            return ParsedQrPayload.TrustedWebUrl(
                raw = trimmed,
                url = trimmed,
                host = host,
            )
        }

        return ParsedQrPayload.Unknown(raw = trimmed, isUrl = true)
    }

    /**
     * 判断目标 URL 是否允许在受控「网页等待」会话中注入当前已登录账号 Cookie。
     *
     * 必须同时满足：
     * 1. 目标 URL 为合法 `https://` 且无 user/password；
     * 2. [allowedPrefixes] 非空；
     * 3. 命中某前缀的同源（host/port）且路径匹配（精确路径或 `/` / `?` 边界）。
     */
    fun isCookieInjectionAllowed(url: String, allowedPrefixes: List<String>): Boolean {
        if (allowedPrefixes.isEmpty()) return false
        val target = parseSafeHttpsUrl(url) ?: return false
        return allowedPrefixes.any { rawPrefix ->
            val prefix = parseSafeHttpsUrl(rawPrefix) ?: return@any false
            if (!target.host.equals(prefix.host, ignoreCase = true)) return@any false
            if (target.effectivePort != prefix.effectivePort) return@any false
            val targetPath = target.encodedPath.ifEmpty { "/" }
            val prefixPath = prefix.encodedPath.ifEmpty { "/" }
            if (prefixPath == "/") return@any true
            targetPath == prefixPath ||
                targetPath.startsWith(if (prefixPath.endsWith("/")) prefixPath else "$prefixPath/")
        }
    }

    /** 从 `https://` URL 中提取 origin（如 `https://music.163.com`）。 */
    fun originOf(url: String): String? {
        val parsed = parseSafeHttpsUrl(url) ?: return null
        val defaultPort = parsed.protocol.defaultPort
        return if (parsed.specifiedPort == defaultPort || parsed.specifiedPort <= 0) {
            "https://${parsed.host}"
        } else {
            "https://${parsed.host}:${parsed.specifiedPort}"
        }
    }

    private fun parseSafeHttpsUrl(raw: String): Url? = runCatching {
        val parsed = Url(raw.trim())
        if (!parsed.protocol.name.equals("https", ignoreCase = true)) return@runCatching null
        if (parsed.host.isBlank() || parsed.user != null || parsed.password != null) return@runCatching null
        parsed
    }.getOrNull()

    private val Url.effectivePort: Int
        get() = if (specifiedPort > 0) specifiedPort else protocol.defaultPort
}
