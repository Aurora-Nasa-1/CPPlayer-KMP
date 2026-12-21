package cp.player.core.backup

/**
 * 零依赖的 RFC 4918 WebDAV `PROPFIND` 多状态 XML 解析器。
 *
 * 兼容常见服务端的命名空间前缀（`d:`、`D:`、`lp1:`、无前缀等）与自闭合 `<collection/>`。
 */
object WebDavXmlParser {

    private val RESPONSE_REGEX = Regex(
        """<(?:[A-Za-z0-9_-]+:)?response\b[^>]*>(.*?)</(?:[A-Za-z0-9_-]+:)?response>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

    private val COLLECTION_REGEX = Regex(
        """<(?:[A-Za-z0-9_-]+:)?collection\b[^>]*>""",
        RegexOption.IGNORE_CASE,
    )

    fun parsePropfindResponse(xml: String, queriedDirName: String? = null): List<WebDavRemoteFile> {
        if (xml.isBlank()) return emptyList()
        val results = mutableListOf<WebDavRemoteFile>()
        for (match in RESPONSE_REGEX.findAll(xml)) {
            val block = match.groupValues[1]
            val hrefRaw = extractTagText(block, "href") ?: continue
            val href = unescapeXml(hrefRaw.trim())
            if (href.isEmpty()) continue
            val name = WebDavUrlUtils.fileNameFromHref(href)
            if (name.isBlank()) continue
            val isDir = href.endsWith('/') || COLLECTION_REGEX.containsMatchIn(block)
            if (isDir && queriedDirName != null && name.equals(queriedDirName, ignoreCase = true)) {
                continue
            }
            val size = extractTagText(block, "getcontentlength")?.trim()?.toLongOrNull() ?: 0L
            val lastMod = extractTagText(block, "getlastmodified")?.trim()?.let(::unescapeXml).orEmpty()
            results.add(
                WebDavRemoteFile(
                    name = name,
                    href = href,
                    sizeBytes = size,
                    lastModified = lastMod,
                    isDirectory = isDir,
                ),
            )
        }
        return results
    }

    private fun extractTagText(xml: String, localName: String): String? {
        val pattern = Regex(
            """<(?:[A-Za-z0-9_-]+:)?$localName\b[^>]*>(.*?)</(?:[A-Za-z0-9_-]+:)?$localName>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        return pattern.find(xml)?.groupValues?.getOrNull(1)
    }

    private fun unescapeXml(text: String): String = text
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
}
