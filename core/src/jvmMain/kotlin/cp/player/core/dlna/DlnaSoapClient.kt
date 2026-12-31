package cp.player.core.dlna

import java.net.HttpURLConnection
import java.net.URI

internal class DlnaSoapClient {

    data class SoapResponse(
        val ok: Boolean,
        val statusCode: Int,
        val body: String,
        val errorMessage: String? = null,
    )

    fun invoke(
        controlUrl: String,
        serviceType: String,
        action: String,
        args: List<Pair<String, String>> = emptyList(),
    ): SoapResponse {
        val envelope = buildString {
            append("""<?xml version="1.0" encoding="utf-8"?>""")
            append("""<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" """)
            append("""s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">""")
            append("<s:Body>")
            append("""<u:$action xmlns:u="$serviceType">""")
            for ((name, value) in args) {
                append("<$name>${DlnaXml.escapeXml(value)}</$name>")
            }
            append("</u:$action>")
            append("</s:Body></s:Envelope>")
        }
        val payload = envelope.toByteArray(Charsets.UTF_8)

        var conn: HttpURLConnection? = null
        return try {
            conn = (URI(controlUrl).toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                doOutput = true
                useCaches = false
                setRequestProperty("Content-Type", """text/xml; charset="utf-8"""")
                setRequestProperty("SOAPACTION", "\"$serviceType#$action\"")
                setRequestProperty("Content-Length", payload.size.toString())
                setRequestProperty("User-Agent", "CPPlayer-DLNA/1.0 UPnP/1.1")
            }
            conn.outputStream.use { it.write(payload) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code in 200..299) {
                SoapResponse(ok = true, statusCode = code, body = body)
            } else {
                val upnpError = DlnaXml.extractTagValue(body, "errorDescription")
                    ?: DlnaXml.extractTagValue(body, "faultstring")
                    ?: "HTTP $code"
                SoapResponse(ok = false, statusCode = code, body = body, errorMessage = upnpError)
            }
        } catch (t: Throwable) {
            SoapResponse(
                ok = false,
                statusCode = -1,
                body = "",
                errorMessage = t.message ?: t.javaClass.simpleName,
            )
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    fun setAvTransportUri(
        device: DlnaDevice,
        uri: String,
        metadata: String,
    ): SoapResponse = invoke(
        controlUrl = device.avTransportControlUrl,
        serviceType = DlnaXml.SERVICE_AV_TRANSPORT,
        action = "SetAVTransportURI",
        args = listOf(
            "InstanceID" to "0",
            "CurrentURI" to uri,
            "CurrentURIMetaData" to metadata,
        ),
    )

    fun play(device: DlnaDevice): SoapResponse = invoke(
        controlUrl = device.avTransportControlUrl,
        serviceType = DlnaXml.SERVICE_AV_TRANSPORT,
        action = "Play",
        args = listOf(
            "InstanceID" to "0",
            "Speed" to "1",
        ),
    )

    fun pause(device: DlnaDevice): SoapResponse = invoke(
        controlUrl = device.avTransportControlUrl,
        serviceType = DlnaXml.SERVICE_AV_TRANSPORT,
        action = "Pause",
        args = listOf("InstanceID" to "0"),
    )

    fun stop(device: DlnaDevice): SoapResponse = invoke(
        controlUrl = device.avTransportControlUrl,
        serviceType = DlnaXml.SERVICE_AV_TRANSPORT,
        action = "Stop",
        args = listOf("InstanceID" to "0"),
    )

    fun seek(device: DlnaDevice, positionMs: Long): SoapResponse = invoke(
        controlUrl = device.avTransportControlUrl,
        serviceType = DlnaXml.SERVICE_AV_TRANSPORT,
        action = "Seek",
        args = listOf(
            "InstanceID" to "0",
            "Unit" to "REL_TIME",
            "Target" to DlnaXml.formatDuration(positionMs),
        ),
    )

    fun getPositionInfo(device: DlnaDevice): PositionInfo? {
        val resp = invoke(
            controlUrl = device.avTransportControlUrl,
            serviceType = DlnaXml.SERVICE_AV_TRANSPORT,
            action = "GetPositionInfo",
            args = listOf("InstanceID" to "0"),
        )
        if (!resp.ok) return null
        return PositionInfo(
            relTimeMs = DlnaXml.parseDurationMs(DlnaXml.extractTagValue(resp.body, "RelTime")),
            trackDurationMs = DlnaXml.parseDurationMs(DlnaXml.extractTagValue(resp.body, "TrackDuration")),
        )
    }

    fun getTransportState(device: DlnaDevice): String? {
        val resp = invoke(
            controlUrl = device.avTransportControlUrl,
            serviceType = DlnaXml.SERVICE_AV_TRANSPORT,
            action = "GetTransportInfo",
            args = listOf("InstanceID" to "0"),
        )
        if (!resp.ok) return null
        return DlnaXml.extractTagValue(resp.body, "CurrentTransportState")?.uppercase()
    }

    fun getVolume(device: DlnaDevice): Int? {
        val rcUrl = device.renderingControlUrl ?: return null
        val resp = invoke(
            controlUrl = rcUrl,
            serviceType = DlnaXml.SERVICE_RENDERING_CONTROL,
            action = "GetVolume",
            args = listOf(
                "InstanceID" to "0",
                "Channel" to "Master",
            ),
        )
        if (!resp.ok) return null
        return DlnaXml.extractTagValue(resp.body, "CurrentVolume")?.toIntOrNull()?.coerceIn(0, 100)
    }

    fun setVolume(device: DlnaDevice, percent: Int): SoapResponse {
        val rcUrl = device.renderingControlUrl
            ?: return SoapResponse(false, -1, "", "Device does not support RenderingControl")
        return invoke(
            controlUrl = rcUrl,
            serviceType = DlnaXml.SERVICE_RENDERING_CONTROL,
            action = "SetVolume",
            args = listOf(
                "InstanceID" to "0",
                "Channel" to "Master",
                "DesiredVolume" to percent.coerceIn(0, 100).toString(),
            ),
        )
    }

    fun setMute(device: DlnaDevice, muted: Boolean): SoapResponse {
        val rcUrl = device.renderingControlUrl
            ?: return SoapResponse(false, -1, "", "Device does not support RenderingControl")
        return invoke(
            controlUrl = rcUrl,
            serviceType = DlnaXml.SERVICE_RENDERING_CONTROL,
            action = "SetMute",
            args = listOf(
                "InstanceID" to "0",
                "Channel" to "Master",
                "DesiredMute" to if (muted) "1" else "0",
            ),
        )
    }

    data class PositionInfo(
        val relTimeMs: Long,
        val trackDurationMs: Long,
    )

    private companion object {
        const val CONNECT_TIMEOUT_MS = 5_000
        const val READ_TIMEOUT_MS = 8_000
    }
}
