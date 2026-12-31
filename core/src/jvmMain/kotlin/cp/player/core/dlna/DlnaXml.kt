package cp.player.core.dlna

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.NodeList
import java.io.ByteArrayInputStream
import java.net.URI
import javax.xml.parsers.DocumentBuilderFactory

internal object DlnaXml {

    const val SERVICE_AV_TRANSPORT = "urn:schemas-upnp-org:service:AVTransport:1"
    const val SERVICE_RENDERING_CONTROL = "urn:schemas-upnp-org:service:RenderingControl:1"

    private fun safeDocumentBuilderFactory(): DocumentBuilderFactory =
        DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isExpandEntityReferences = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        }

    fun parseDocument(xml: String): Document? = runCatching {
        safeDocumentBuilderFactory().newDocumentBuilder()
            .parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
    }.getOrNull()

    fun parseDeviceDescription(locationUrl: String, xml: String, nowMs: Long): DlnaDevice? {
        val doc = parseDocument(xml) ?: return null
        val root = doc.documentElement ?: return null

        val urlBase = firstText(root, "URLBase")?.takeIf { it.isNotBlank() } ?: locationUrl
        val deviceEl = firstChildElement(root, "device") ?: return null

        val friendlyName = firstText(deviceEl, "friendlyName")?.trim().orEmpty()
            .ifBlank { firstText(deviceEl, "modelName")?.trim().orEmpty() }
            .ifBlank { return null }
        val udn = firstText(deviceEl, "UDN")?.trim().orEmpty().ifBlank { locationUrl }
        val manufacturer = firstText(deviceEl, "manufacturer")?.trim()?.takeIf { it.isNotBlank() }
        val modelName = firstText(deviceEl, "modelName")?.trim()?.takeIf { it.isNotBlank() }

        val services = collectElementsByTag(deviceEl, "service")
        var avTransportUrl: String? = null
        var renderingControlUrl: String? = null

        for (service in services) {
            val serviceType = firstText(service, "serviceType").orEmpty()
            val controlUrl = firstText(service, "controlURL")?.trim().orEmpty()
            if (controlUrl.isEmpty()) continue
            val resolved = resolveUrl(urlBase, controlUrl) ?: continue
            when {
                avTransportUrl == null && serviceType.contains(":AVTransport:", ignoreCase = true) ->
                    avTransportUrl = resolved
                renderingControlUrl == null && serviceType.contains(":RenderingControl:", ignoreCase = true) ->
                    renderingControlUrl = resolved
            }
        }

        val finalAv = avTransportUrl ?: return null
        val host = runCatching { URI(locationUrl).host }.getOrNull().orEmpty()
        return DlnaDevice(
            id = udn,
            friendlyName = friendlyName,
            host = host,
            locationUrl = locationUrl,
            avTransportControlUrl = finalAv,
            renderingControlUrl = renderingControlUrl,
            manufacturer = manufacturer,
            modelName = modelName,
            lastSeenAt = nowMs,
        )
    }

    fun extractTagValue(xml: String, tagName: String): String? {
        val doc = parseDocument(xml)
        if (doc != null) {
            val list = doc.getElementsByTagName(tagName)
            if (list.length > 0) {
                return list.item(0)?.textContent?.trim()
            }
            // Fallback for namespace-prefixed tags like s:Fault or u:RelTime
            val all = doc.getElementsByTagName("*")
            for (i in 0 until all.length) {
                val node = all.item(i)
                val local = node.nodeName.substringAfter(':')
                if (local.equals(tagName, ignoreCase = true)) {
                    return node.textContent?.trim()
                }
            }
        }
        val regex = Regex("<(?:[a-zA-Z0-9_-]+:)?$tagName(?:\\s[^>]*)?>([\\s\\S]*?)</(?:[a-zA-Z0-9_-]+:)?$tagName>", RegexOption.IGNORE_CASE)
        return regex.find(xml)?.groupValues?.getOrNull(1)?.let(::unescapeXml)?.trim()
    }

    fun buildDidlLite(
        mediaUrl: String,
        title: String,
        artist: String,
        album: String,
        coverUrl: String?,
        mimeType: String,
        durationMs: Long,
    ): String {
        val safeTitle = escapeXml(title.ifBlank { "CPPlayer Audio" })
        val safeArtist = escapeXml(artist)
        val safeAlbum = escapeXml(album)
        val safeUrl = escapeXml(mediaUrl)
        val safeMime = escapeXml(mimeType.ifBlank { "audio/mpeg" })
        val durationAttr = if (durationMs > 0L) " duration=\"${formatDuration(durationMs)}\"" else ""
        val artTag = coverUrl?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            ?.let { "<upnp:albumArtURI>${escapeXml(it)}</upnp:albumArtURI>" }
            .orEmpty()
        val artistTag = if (safeArtist.isNotEmpty()) {
            "<upnp:artist>$safeArtist</upnp:artist><dc:creator>$safeArtist</dc:creator>"
        } else {
            ""
        }
        val albumTag = if (safeAlbum.isNotEmpty()) "<upnp:album>$safeAlbum</upnp:album>" else ""

        return buildString {
            append("""<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" """)
            append("""xmlns:dc="http://purl.org/dc/elements/1.1/" """)
            append("""xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">""")
            append("""<item id="0" parentID="-1" restricted="1">""")
            append("<dc:title>$safeTitle</dc:title>")
            append(artistTag)
            append(albumTag)
            append(artTag)
            append("<upnp:class>object.item.audioItem.musicTrack</upnp:class>")
            append("""<res protocolInfo="http-get:*:$safeMime:*"$durationAttr>$safeUrl</res>""")
            append("</item></DIDL-Lite>")
        }
    }

    fun escapeXml(value: String): String = buildString(value.length) {
        for (ch in value) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }

    fun unescapeXml(value: String): String = value
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")

    fun formatDuration(ms: Long): String {
        val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return "%d:%02d:%02d".format(hours, minutes, seconds)
    }

    fun parseDurationMs(text: String?): Long {
        if (text.isNullOrBlank()) return 0L
        val clean = text.trim()
        if (clean.equals("NOT_IMPLEMENTED", ignoreCase = true) || clean == "0") return 0L
        val parts = clean.substringBefore('.').split(':')
        if (parts.size != 3) return 0L
        val h = parts[0].toLongOrNull() ?: return 0L
        val m = parts[1].toLongOrNull() ?: return 0L
        val s = parts[2].toLongOrNull() ?: return 0L
        return ((h * 3600L) + (m * 60L) + s) * 1000L
    }

    private fun resolveUrl(base: String, target: String): String? = runCatching {
        URI(base).resolve(target).toString()
    }.getOrNull()

    private fun firstChildElement(parent: Element, tagName: String): Element? {
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node is Element && node.tagName.substringAfter(':').equals(tagName, ignoreCase = true)) {
                return node
            }
        }
        return null
    }

    private fun firstText(parent: Element, tagName: String): String? =
        firstChildElement(parent, tagName)?.textContent

    private fun collectElementsByTag(parent: Element, tagName: String): List<Element> {
        val list: NodeList = parent.getElementsByTagName(tagName)
        val out = ArrayList<Element>(list.length)
        for (i in 0 until list.length) {
            val item = list.item(i)
            if (item is Element) out.add(item)
        }
        return out
    }
}
