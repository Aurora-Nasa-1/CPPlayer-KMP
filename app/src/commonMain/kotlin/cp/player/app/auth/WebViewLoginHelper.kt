package cp.player.app.auth

import cp.player.core.provider.ProviderWebViewLoginRule
import io.ktor.http.Url
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * WebView 登录的 Cookie / localStorage 过滤、动态规则解析与完成判定纯逻辑（commonMain 公共实现）。
 *
 * Android `WebView` + `CookieManager` 与桌面 WebView2 / Chromium CDP 共用同一套规则，
 * 确保两端对键名过滤、去重顺序、`requiredCookieKeys`、`completionUrlPrefixes`、
 * `localStorageKeys` 与 `webview.url` 动态下发配置的行为完全一致。
 */
object WebViewCookieCollector {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /** `webview.url` 响应中解析出的动态会话标识与可选规则覆盖。 */
    data class DynamicWebViewConfig(
        val sessionId: String?,
        val ruleOverride: ProviderWebViewLoginRule?,
    )

    /**
     * 把按来源顺序读取到的多段 Cookie 串合并为规范的 `k=v; k=v`。
     *
     * - 同名键后者覆盖前者（`LinkedHashMap`）；
     * - 若 [allowedKeys] 非空，只保留名称命中白名单的 Cookie；
     * - 若一个有效字段都没留下则返回 `null`。
     */
    fun mergeRawCookieHeaders(
        rawHeaders: List<String>,
        allowedKeys: List<String> = emptyList(),
    ): String? {
        val pairs = LinkedHashMap<String, String>()
        for (raw in rawHeaders) {
            val normalized = CookieLogin.normalize(raw) ?: continue
            for (segment in normalized.split(';')) {
                val part = segment.trim()
                val eq = part.indexOf('=')
                if (eq <= 0) continue
                val name = part.substring(0, eq).trim()
                val value = part.substring(eq + 1).trim()
                if (name.isEmpty() || value.isEmpty()) continue
                pairs[name] = value
            }
        }
        return filterAndJoin(pairs, allowedKeys)
    }

    /** 合并来自 CDP 等结构化接口的 `(name, value)` 列表。 */
    fun mergeCookiePairs(
        cookies: List<Pair<String, String>>,
        allowedKeys: List<String> = emptyList(),
    ): String? {
        val pairs = LinkedHashMap<String, String>()
        for ((rawName, rawValue) in cookies) {
            val name = rawName.trim()
            val value = rawValue.trim()
            if (name.isEmpty() || value.isEmpty()) continue
            pairs[name] = value
        }
        return filterAndJoin(pairs, allowedKeys)
    }

    /** 检查合并后的 Cookie / localStorage 集合中是否包含全部 [requiredKeys]（且值非空）。 */
    fun hasAllRequiredKeys(
        cookieHeader: String?,
        requiredKeys: List<String>,
        localStorage: Map<String, String> = emptyMap(),
    ): Boolean {
        val required = requiredKeys.map { it.trim() }.filter { it.isNotEmpty() }
        if (required.isEmpty()) return false
        val cookieMap = if (cookieHeader.isNullOrBlank()) emptyMap() else parseToMap(cookieHeader)
        return required.all { key ->
            !cookieMap[key].isNullOrBlank() || !localStorage[key].isNullOrBlank()
        }
    }

    /** 判断当前页面 URL 是否命中任一完成前缀。 */
    fun matchesCompletionUrl(currentUrl: String?, prefixes: List<String>): Boolean {
        val url = currentUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        return prefixes.any { prefix ->
            val trimmed = prefix.trim()
            trimmed.isNotEmpty() && url.startsWith(trimmed, ignoreCase = false)
        }
    }

    /** 判断当前页面 URL 的 origin 是否命中 [allowedCookieUrls] 中的任一 origin（用于限制 JS 提取范围）。 */
    fun isAllowedOrigin(currentUrl: String?, allowedCookieUrls: List<String>): Boolean {
        val currentOrigin = originOf(currentUrl) ?: return false
        return allowedCookieUrls.any { originOf(it).equals(currentOrigin, ignoreCase = true) }
    }

    /** 提取用于向用户透明告知的目标域名列表（去重保序）。 */
    fun disclosureHosts(urls: List<String>): List<String> = buildList {
        val seen = LinkedHashSet<String>()
        for (raw in urls) {
            val host = runCatching { Url(raw.trim()).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: continue
            if (seen.add(host.lowercase())) add(host)
        }
    }

    /**
     * 解析 `AuthAction.WEBVIEW_URL` 返回的 `key`（或挑战 `extraJson` 风格 JSON 串）。
     *
     * 支持的动态字段（均可选）：
     * - `sessionId` / `key`：会话标识
     * - `cookieUrls` / `cookieDomains`：目标 URL 或域名（域名自动规整为 `https://<domain>`）
     * - `cookieKeys`：白名单 Cookie 键名
     * - `requiredCookieKeys`：自动完成必须存在的键名（匹配 Cookie 或 localStorage）
     * - `completionUrlPrefixes`：完成页 https 前缀
     * - `localStorageKeys`：从目标页 `window.localStorage` 读取的键名白名单
     * - `cookieScript` / `localStorageScript`：音源提供的 JS 凭证提取脚本
     * - `userAgent`：自定义 UA
     * - `mode`：`"cookie"` | `"action"` | `"hybrid"`
     *
     * 如果 [rawPayload] 不是 JSON 对象（例如纯文本 `sessionId`），原样作为 `sessionId` 返回。
     */
    fun parseDynamicWebViewConfig(
        rawPayload: String?,
        fallbackLoginUrl: String,
    ): DynamicWebViewConfig {
        val trimmed = rawPayload?.trim()?.takeIf { it.isNotEmpty() }
            ?: return DynamicWebViewConfig(sessionId = null, ruleOverride = null)
        if (!trimmed.startsWith("{")) {
            return DynamicWebViewConfig(sessionId = trimmed, ruleOverride = null)
        }
        val obj = runCatching { json.parseToJsonElement(trimmed).jsonObject }.getOrNull()
            ?: return DynamicWebViewConfig(sessionId = trimmed, ruleOverride = null)

        val sessionId = obj.stringOrNull("sessionId") ?: obj.stringOrNull("key")
        val rawUrls = buildList {
            addAll(obj.stringList("cookieUrls"))
            for (domain in obj.stringList("cookieDomains")) {
                val clean = domain.trim().removePrefix("https://").removePrefix("http://").trimStart('.').trimEnd('/')
                if (clean.isNotEmpty() && '/' !in clean && ' ' !in clean) {
                    add("https://$clean")
                }
            }
        }.distinct()

        val cookieKeys = obj.stringList("cookieKeys")
        val requiredCookieKeys = obj.stringList("requiredCookieKeys")
        val completionPrefixes = obj.stringList("completionUrlPrefixes")
        val localStorageKeys = obj.stringList("localStorageKeys")
        val cookieScript = obj.stringOrNull("cookieScript") ?: obj.stringOrNull("localStorageScript")
        val userAgent = obj.stringOrNull("userAgent")
        val mode = obj.stringOrNull("mode") ?: "hybrid"

        val hasRuleFields = rawUrls.isNotEmpty() || cookieKeys.isNotEmpty() ||
            requiredCookieKeys.isNotEmpty() || completionPrefixes.isNotEmpty() ||
            localStorageKeys.isNotEmpty() || cookieScript != null || userAgent != null ||
            obj.containsKey("mode")
        if (!hasRuleFields) {
            return DynamicWebViewConfig(sessionId = sessionId, ruleOverride = null)
        }

        val candidate = ProviderWebViewLoginRule(
            loginUrl = fallbackLoginUrl,
            cookieUrls = rawUrls,
            cookieKeys = cookieKeys,
            requiredCookieKeys = requiredCookieKeys,
            completionUrlPrefixes = completionPrefixes,
            localStorageKeys = localStorageKeys,
            cookieScript = cookieScript,
            userAgent = userAgent,
            mode = mode,
        )
        // 安全校验失败时丢弃不合法动态规则，保留合法 sessionId。
        val validRule = if (candidate.validationError() == null) candidate else null
        return DynamicWebViewConfig(sessionId = sessionId, ruleOverride = validRule)
    }

    /** 合并静态 manifest 规则与 `webview.url` 动态下发规则（动态非空字段优先覆盖）。 */
    fun mergeRules(
        base: ProviderWebViewLoginRule?,
        dynamic: ProviderWebViewLoginRule?,
        resolvedLoginUrl: String,
    ): ProviderWebViewLoginRule {
        val cookieUrls = dynamic?.cookieUrls?.takeIf { it.isNotEmpty() }
            ?: base?.cookieUrls?.takeIf { it.isNotEmpty() }
            ?: listOfNotNull(originOf(resolvedLoginUrl))
        return ProviderWebViewLoginRule(
            loginUrl = resolvedLoginUrl,
            cookieUrls = cookieUrls,
            cookieKeys = dynamic?.cookieKeys?.takeIf { it.isNotEmpty() } ?: base?.cookieKeys.orEmpty(),
            requiredCookieKeys = dynamic?.requiredCookieKeys?.takeIf { it.isNotEmpty() }
                ?: base?.requiredCookieKeys.orEmpty(),
            completionUrlPrefixes = dynamic?.completionUrlPrefixes?.takeIf { it.isNotEmpty() }
                ?: base?.completionUrlPrefixes.orEmpty(),
            localStorageKeys = dynamic?.localStorageKeys?.takeIf { it.isNotEmpty() }
                ?: base?.localStorageKeys.orEmpty(),
            cookieScript = dynamic?.resolvedCookieScript ?: base?.resolvedCookieScript,
            userAgent = dynamic?.resolvedUserAgent ?: base?.resolvedUserAgent,
            mode = dynamic?.resolvedMode ?: base?.resolvedMode ?: "action",
        )
    }

    /**
     * 生成只读的 `localStorage` 提取 JS 表达式，返回 JSON 字符串 `{"k":"v",...}`。
     * 所有键名均经过 JSON 字符串转义，避免注入。
     */
    fun buildLocalStorageReadScript(keys: List<String>): String? {
        val cleanKeys = keys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleanKeys.isEmpty()) return null
        val keysJson = JsonArray(cleanKeys.map { JsonPrimitive(it) }).toString()
        return """
            (function(){
              try {
                var keys = $keysJson;
                var out = {};
                if (window.localStorage) {
                  for (var i = 0; i < keys.length; i++) {
                    var k = keys[i];
                    var v = window.localStorage.getItem(k);
                    if (v !== null && v !== undefined && String(v).length > 0) {
                      out[k] = String(v);
                    }
                  }
                }
                return JSON.stringify(out);
              } catch (e) {
                return "{}";
              }
            })()
        """.trimIndent()
    }

    /**
     * 包装音源提供的凭证提取 JS 脚本，使其无论写成表达式还是带 `return` 的函数体都能返回字符串。
     * 若返回对象/数组则自动 `JSON.stringify`。
     */
    fun wrapCookieScript(script: String): String {
        val body = script.trim()
        val isMultiStatement = body.contains('\n') || body.contains(';') || body.startsWith("return ")
        val inner = if (isMultiStatement) body else "return ($body);"
        return """
            (function(){
              try {
                var r = (function(){ $inner })();
                if (r === null || r === undefined) return "";
                if (typeof r === "string") return r;
                return JSON.stringify(r);
              } catch (e) {
                return "";
              }
            })()
        """.trimIndent()
    }

    /** 解析 [buildLocalStorageReadScript] 返回的 JSON 字符串为非空键值 Map。 */
    fun parseLocalStorageJson(raw: String?): Map<String, String> {
        val trimmed = raw?.trim()?.takeIf { it.startsWith("{") } ?: return emptyMap()
        val obj = runCatching { json.parseToJsonElement(trimmed).jsonObject }.getOrNull() ?: return emptyMap()
        val map = LinkedHashMap<String, String>()
        for ((k, v) in obj) {
            val value = v.jsonPrimitive.contentOrNull?.takeIf { it.isNotEmpty() } ?: continue
            map[k] = value
        }
        return map
    }

    /**
     * 将抓取到的 Cookie、`localStorage` Map 与脚本返回值合并为提交给宿主或 `webview.check` 的最终凭证串。
     *
     * - 仅 Cookie：直接返回规范化 Cookie；
     * - 仅 `scriptResult`：原样返回（去除外层 JSON 引号时由调用方解析）；
     * - 仅 `localStorage`：拼成 `k=v; k=v`（若只有单键也可兼容）或与 Cookie 合并去重。
     */
    fun combineCapturedCredential(
        cookieHeader: String?,
        localStorage: Map<String, String>,
        scriptResult: String?,
    ): String? {
        val cleanScript = scriptResult?.trim()?.takeIf { it.isNotEmpty() }
        val cleanCookie = cookieHeader?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanScript != null && cleanCookie == null && localStorage.isEmpty()) {
            return cleanScript
        }
        if (localStorage.isEmpty()) {
            return cleanCookie ?: cleanScript
        }
        val merged = LinkedHashMap<String, String>()
        if (cleanCookie != null) {
            merged.putAll(parseToMap(cleanCookie))
        }
        for ((k, v) in localStorage) {
            if (k.isNotBlank() && v.isNotBlank()) merged[k] = v
        }
        if (merged.isEmpty()) return cleanScript
        return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    /** 构造 `hybrid` 模式下回传给 `webview.check(challengeCookie = ...)` 的 JSON（含 storage/script 时）或原始 Cookie。 */
    fun buildHybridChallengePayload(
        cookieHeader: String?,
        localStorage: Map<String, String>,
        scriptResult: String?,
    ): String? {
        val cleanScript = scriptResult?.trim()?.takeIf { it.isNotEmpty() }
        if (localStorage.isEmpty() && cleanScript == null) {
            return cookieHeader?.trim()?.takeIf { it.isNotEmpty() }
        }
        val map = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>()
        cookieHeader?.trim()?.takeIf { it.isNotEmpty() }?.let {
            map["cookie"] = JsonPrimitive(it)
        }
        if (localStorage.isNotEmpty()) {
            map["localStorage"] = JsonObject(localStorage.mapValues { (_, v) -> JsonPrimitive(v) })
        }
        if (cleanScript != null) {
            map["scriptResult"] = JsonPrimitive(cleanScript)
        }
        return JsonObject(map).toString()
    }

    private fun originOf(url: String?): String? = runCatching {
        val parsed = Url(url?.trim().orEmpty())
        if (parsed.protocol.name != "https" || parsed.host.isBlank()) return@runCatching null
        val defaultPort = parsed.protocol.defaultPort
        if (parsed.specifiedPort == defaultPort || parsed.specifiedPort <= 0) {
            "https://${parsed.host}"
        } else {
            "https://${parsed.host}:${parsed.specifiedPort}"
        }
    }.getOrNull()

    private fun JsonObject.stringOrNull(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.stringList(key: String): List<String> {
        val arr = this[key] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
    }

    private fun filterAndJoin(
        pairs: LinkedHashMap<String, String>,
        allowedKeys: List<String>,
    ): String? {
        if (pairs.isEmpty()) return null
        val allowed = allowedKeys.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val entries = if (allowed.isEmpty()) {
            pairs.entries
        } else {
            pairs.entries.filter { it.key in allowed }
        }
        if (entries.isEmpty()) return null
        return entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private fun parseToMap(cookieHeader: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        for (segment in cookieHeader.split(';')) {
            val part = segment.trim()
            val eq = part.indexOf('=')
            if (eq <= 0) continue
            val name = part.substring(0, eq).trim()
            val value = part.substring(eq + 1).trim()
            if (name.isNotEmpty() && value.isNotEmpty()) {
                map[name] = value
            }
        }
        return map
    }
}
