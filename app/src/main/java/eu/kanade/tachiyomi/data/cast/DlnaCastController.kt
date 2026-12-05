package eu.kanade.tachiyomi.data.cast

import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.TimeUnit

private const val AV_TRANSPORT_SCHEMA = "urn:schemas-upnp-org:service:AVTransport:1"

internal fun buildSoapEnvelope(actionName: String, bodyContentXml: String): String {
    return """
        <?xml version="1.0" encoding="utf-8"?>
        <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
          <s:Body>
            <u:$actionName xmlns:u="$AV_TRANSPORT_SCHEMA">
              $bodyContentXml
            </u:$actionName>
          </s:Body>
        </s:Envelope>
    """.trimIndent()
}

internal fun xmlEscape(value: String): String {
    return value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}

internal fun formatDlnaTime(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    val h = safe / 3600
    val m = (safe % 3600) / 60
    val s = safe % 60
    return "%02d:%02d:%02d".format(h, m, s)
}

/**
 * Pure DLNA UPnP AVTransport + DIAL HTTP/SOAP transport controller.
 */
class DlnaCastController(
    private val network: NetworkHelper = Injekt.get(),
) {
    private val castHttpClient: OkHttpClient by lazy {
        network.client.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .build()
    }

    suspend fun startPlayback(
        device: DiscoveredCastDevice,
        mediaUrl: String,
        title: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            when (device.kind) {
                CastDeviceKind.DLNA_MEDIA_RENDERER -> {
                    val controlUrl = device.avTransportControlUrl
                        ?: error("Device missing AVTransport control URL")
                    val didl = """
                        <DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">
                          <item id="0" parentID="-1" restricted="1">
                            <dc:title>${xmlEscape(title)}</dc:title>
                            <upnp:class>object.item.videoItem</upnp:class>
                            <res protocolInfo="http-get:*:video/mp4:*">${xmlEscape(mediaUrl)}</res>
                          </item>
                        </DIDL-Lite>
                    """.trimIndent()

                    sendSoapAction(
                        controlUrl = controlUrl,
                        action = "SetAVTransportURI",
                        innerXml = """
                            <InstanceID>0</InstanceID>
                            <CurrentURI>${xmlEscape(mediaUrl)}</CurrentURI>
                            <CurrentURIMetaData>${xmlEscape(didl)}</CurrentURIMetaData>
                        """.trimIndent(),
                    )
                    sendSoapAction(
                        controlUrl = controlUrl,
                        action = "Play",
                        innerXml = """
                            <InstanceID>0</InstanceID>
                            <Speed>1</Speed>
                        """.trimIndent(),
                    )
                }
                CastDeviceKind.DIAL_TV -> {
                    val appBase = device.dialApplicationUrl?.trimEnd('/')
                        ?: error("Device missing DIAL Application-URL")
                    val body = "v=${java.net.URLEncoder.encode(mediaUrl, "UTF-8")}"
                        .toRequestBody("application/x-www-form-urlencoded".toMediaType())
                    val req = Request.Builder()
                        .url("$appBase/YouTube")
                        .post(body)
                        .build()
                    castHttpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            error("DIAL launch returned HTTP ${resp.code}")
                        }
                    }
                }
            }
        }
    }

    suspend fun pause(device: DiscoveredCastDevice): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val controlUrl = device.avTransportControlUrl ?: return@runCatching
            sendSoapAction(controlUrl, "Pause", "<InstanceID>0</InstanceID>")
        }
    }

    suspend fun resume(device: DiscoveredCastDevice): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val controlUrl = device.avTransportControlUrl ?: return@runCatching
            sendSoapAction(controlUrl, "Play", "<InstanceID>0</InstanceID><Speed>1</Speed>")
        }
    }

    suspend fun seek(device: DiscoveredCastDevice, positionSeconds: Int): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val controlUrl = device.avTransportControlUrl ?: return@runCatching
            val target = formatDlnaTime(positionSeconds)
            sendSoapAction(
                controlUrl,
                "Seek",
                "<InstanceID>0</InstanceID><Unit>REL_TIME</Unit><Target>$target</Target>",
            )
        }
    }

    suspend fun stop(device: DiscoveredCastDevice): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val controlUrl = device.avTransportControlUrl ?: return@runCatching
            sendSoapAction(controlUrl, "Stop", "<InstanceID>0</InstanceID>")
        }
    }

    private fun sendSoapAction(controlUrl: String, action: String, innerXml: String) {
        val envelope = buildSoapEnvelope(action, innerXml)
        val request = Request.Builder()
            .url(controlUrl)
            .header("Content-Type", "text/xml; charset=\"utf-8\"")
            .header("SOAPACTION", "\"$AV_TRANSPORT_SCHEMA#$action\"")
            .post(envelope.toRequestBody("text/xml; charset=\"utf-8\"".toMediaType()))
            .build()
        castHttpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                error("SOAP $action failed (HTTP ${resp.code})")
            }
        }
    }
}
