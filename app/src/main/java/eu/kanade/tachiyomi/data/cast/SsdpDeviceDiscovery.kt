package eu.kanade.tachiyomi.data.cast

import android.content.Context
import android.net.wifi.WifiManager
import androidx.compose.runtime.Immutable
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.TimeUnit

enum class CastDeviceKind {
    DLNA_MEDIA_RENDERER,
    DIAL_TV,
}

@Immutable
data class DiscoveredCastDevice(
    val usn: String,
    val friendlyName: String,
    val host: String,
    val locationUrl: String,
    val kind: CastDeviceKind,
    val avTransportControlUrl: String? = null,
    val dialApplicationUrl: String? = null,
)

/**
 * Pure SSDP HTTP-over-UDP response header parser (usable in JVM unit tests).
 */
internal fun parseSsdpResponseLocation(packetText: String): Pair<String, String?>? {
    var location: String? = null
    var usn: String? = null
    packetText.lineSequence().forEach { rawLine ->
        val colon = rawLine.indexOf(':')
        if (colon <= 0) return@forEach
        val key = rawLine.substring(0, colon).trim().lowercase()
        val value = rawLine.substring(colon + 1).trim()
        when (key) {
            "location" -> location = value
            "usn" -> usn = value
        }
    }
    val resolvedLocation = location?.takeIf { it.startsWith("http", ignoreCase = true) } ?: return null
    return resolvedLocation to usn
}

internal fun extractXmlTagValue(xml: String, tagLocalName: String): String? {
    val pattern = Regex(
        """<(?:[a-zA-Z0-9_-]+:)?${Regex.escape(tagLocalName)}\b[^>]*>(.*?)</(?:[a-zA-Z0-9_-]+:)?${Regex.escape(tagLocalName)}>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )
    return pattern.find(xml)?.groupValues?.getOrNull(1)?.trim()
}

internal fun resolveUpnpControlUrl(descriptionUrl: String, xmlBody: String): String? {
    val serviceBlockPattern = Regex(
        """<(?:[a-zA-Z0-9_-]+:)?service\b[^>]*>(.*?)</(?:[a-zA-Z0-9_-]+:)?service>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )
    for (match in serviceBlockPattern.findAll(xmlBody)) {
        val block = match.groupValues[1]
        val serviceType = extractXmlTagValue(block, "serviceType").orEmpty()
        if (!serviceType.contains("AVTransport", ignoreCase = true)) continue
        val rawControlUrl = extractXmlTagValue(block, "controlURL") ?: continue
        return runCatching {
            URI(descriptionUrl).resolve(rawControlUrl).toString()
        }.getOrNull()
    }
    return null
}

/**
 * Discovers DLNA UPnP MediaRenderers and DIAL receivers over SSDP multicast `239.255.255.250:1900`.
 */
class SsdpDeviceDiscovery(
    private val network: NetworkHelper = Injekt.get(),
) {
    private val localHttpClient: OkHttpClient by lazy {
        network.client.newBuilder()
            .connectTimeout(2500, TimeUnit.MILLISECONDS)
            .readTimeout(2500, TimeUnit.MILLISECONDS)
            .build()
    }

    suspend fun discover(context: Context, scanMillis: Long = 2200L): List<DiscoveredCastDevice> =
        withContext(Dispatchers.IO) {
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val multicastLock = runCatching {
                wifiManager?.createMulticastLock("tadami_ssdp_cast")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }.getOrNull()

            val discoveredLocations = linkedMapOf<String, String>()
            val socket = runCatching { DatagramSocket(null).apply { reuseAddress = true; bind(InetSocketAddress(0)) } }
                .getOrNull()
                ?: return@withContext emptyList()

            try {
                socket.soTimeout = 450
                val group = InetAddress.getByName("239.255.255.250")
                val searchTargets = listOf(
                    "urn:schemas-upnp-org:device:MediaRenderer:1",
                    "urn:schemas-upnp-org:service:AVTransport:1",
                    "urn:dial-multiscreen-org:service:dial:1",
                )
                searchTargets.forEach { st ->
                    val payload = (
                        "M-SEARCH * HTTP/1.1\r\n" +
                            "HOST: 239.255.255.250:1900\r\n" +
                            "MAN: \"ssdp:discover\"\r\n" +
                            "MX: 2\r\n" +
                            "ST: $st\r\n\r\n"
                        ).toByteArray(Charsets.UTF_8)
                    runCatching {
                        socket.send(DatagramPacket(payload, payload.size, group, 1900))
                    }
                }

                val deadline = System.currentTimeMillis() + scanMillis
                val buffer = ByteArray(4096)
                while (System.currentTimeMillis() < deadline) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    val received = runCatching {
                        socket.receive(packet)
                        true
                    }.getOrDefault(false)
                    if (!received) continue
                    val text = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    val parsed = parseSsdpResponseLocation(text) ?: continue
                    val (loc, usn) = parsed
                    if (!discoveredLocations.containsKey(loc)) {
                        discoveredLocations[loc] = usn ?: loc
                    }
                }
            } finally {
                runCatching { socket.close() }
                runCatching {
                    if (multicastLock?.isHeld == true) multicastLock.release()
                }
            }

            discoveredLocations.entries.mapNotNull { (locationUrl, usn) ->
                inspectDeviceDescription(locationUrl, usn)
            }
        }

    private fun inspectDeviceDescription(locationUrl: String, usn: String): DiscoveredCastDevice? {
        return runCatching {
            val response = localHttpClient.newCall(GET(locationUrl)).execute()
            val dialAppUrl = response.header("Application-URL")
            val xml = response.body.string()
            response.close()

            val friendlyName = extractXmlTagValue(xml, "friendlyName")
                ?: URI(locationUrl).host
                ?: "DLNA Receiver"
            val host = URI(locationUrl).host ?: locationUrl
            val avControl = resolveUpnpControlUrl(locationUrl, xml)

            when {
                avControl != null -> DiscoveredCastDevice(
                    usn = usn,
                    friendlyName = friendlyName,
                    host = host,
                    locationUrl = locationUrl,
                    kind = CastDeviceKind.DLNA_MEDIA_RENDERER,
                    avTransportControlUrl = avControl,
                    dialApplicationUrl = dialAppUrl,
                )
                !dialAppUrl.isNullOrBlank() -> DiscoveredCastDevice(
                    usn = usn,
                    friendlyName = friendlyName,
                    host = host,
                    locationUrl = locationUrl,
                    kind = CastDeviceKind.DIAL_TV,
                    dialApplicationUrl = dialAppUrl,
                )
                else -> null
            }
        }.getOrNull()
    }
}
