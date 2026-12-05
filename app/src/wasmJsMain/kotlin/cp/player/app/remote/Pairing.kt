package cp.player.app.remote

/**
 * 配对输入解析（链接 / 地址 / 令牌）。
 *
 * 配对链接的形状是 `http://192.168.1.7:8080/web/#token=<32hex>`：
 * - `host:port` 在路径里；
 * - 令牌在 **fragment**（`#` 之后）——片段不随请求发出，也不进访问日志。
 *
 * 这里同时接受「整条链接」和「只有地址」两种粘贴方式：用户从桌面端复制过来的
 * 多半是整条链接，而从 GitHub Pages 打开的页面只可能手填地址 + 令牌。
 */

/** 片段 → 参数表；只做 `key=value` 切分，不做 query 那套 `+` → 空格语义。 */
internal fun parseFragmentParams(fragment: String): Map<String, String> =
    fragment.removePrefix("#")
        .split('&')
        .mapNotNull { part ->
            val trimmed = part.trim()
            if (trimmed.isEmpty()) return@mapNotNull null
            val separator = trimmed.indexOf('=')
            if (separator <= 0) trimmed to "" else trimmed.substring(0, separator) to trimmed.substring(separator + 1)
        }
        .toMap()

/**
 * 把用户输入归一成 `scheme://host[:port]`。
 *
 * - 补 `http://`（配对链接永远是明文 HTTP；HTTPS 只在隧道/反代之后才有意义）；
 * - 去掉 `/web/` 与任何路径、参数、片段 —— 数据面自己会拼 `/api/v1`、`/stream`。
 */
internal fun normalizeBaseUrl(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return trimmed
    val withScheme = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
        trimmed
    } else {
        "http://" + trimmed.trimStart('/')
    }
    val withoutFragment = withScheme.substringBefore('#')
    val schemeEnd = withoutFragment.indexOf("://")
    val hostStart = if (schemeEnd >= 0) schemeEnd + 3 else 0
    val authorityEnd = withoutFragment.indexOf('/', hostStart)
    val authority = if (authorityEnd < 0) withoutFragment else withoutFragment.substring(0, authorityEnd)
    return authority.trimEnd('/')
}

/**
 * 处理「连接」按钮：输入可能是整条配对链接，也可能只是地址 + 单独填的令牌。
 *
 * @return 归一后的 (baseUrl, token)；令牌优先级：输入里带的 > 输入框里的。
 */
internal fun resolvePairing(input: String, token: String): Pair<String, String> {
    val hashIndex = input.indexOf('#')
    val fragment = if (hashIndex >= 0) parseFragmentParams(input.substring(hashIndex + 1)) else emptyMap()
    val basePart = if (hashIndex >= 0) input.substring(0, hashIndex) else input
    val host = fragment["host"]?.takeIf { it.isNotBlank() }
    val base = normalizeBaseUrl(host ?: basePart)
    val tokenFromLink = fragment["token"]?.takeIf { it.isNotBlank() }
    return base to (tokenFromLink ?: token.trim())
}

/**
 * HTTPS 页面向 `http://` 的**非回环**地址发请求会被浏览器按混合内容拦掉
 * （Chromium / Firefox / Safari 都拦，且报错是笼统的网络错误，很难看出原因）。
 *
 * 回环地址（`127.0.0.1` / `localhost` / `::1`）被规范视为「可能可信」，因此放行 ——
 * 这也意味着「在服务器这台电脑上打开 GitHub Pages 版页面」是能连通的。
 */
internal fun mixedContentBlocked(pageProtocol: String, baseUrl: String): Boolean {
    if (pageProtocol != "https:") return false
    if (!baseUrl.startsWith("http://")) return false
    val host = baseUrl.removePrefix("http://").substringBefore('/').substringBefore(':')
    return host != "127.0.0.1" && host != "localhost" && host != "::1" && host != "[::1]"
}
