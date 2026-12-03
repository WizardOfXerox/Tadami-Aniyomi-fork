package eu.kanade.tachiyomi.data.cache

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import logcat.LogPriority
import logcat.logcat
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal data class ByteRangeRequest(
    val start: Long,
    val endInclusive: Long,
    val isPartial: Boolean,
)

internal fun parseHttpByteRangeHeader(
    rangeHeader: String?,
    contentLength: Long,
): ByteRangeRequest? {
    if (contentLength <= 0L) return null
    val lastByte = contentLength - 1L
    if (rangeHeader.isNullOrBlank()) {
        return ByteRangeRequest(start = 0L, endInclusive = lastByte, isPartial = false)
    }
    val match = Regex("""bytes=(\d*)-(\d*)""", RegexOption.IGNORE_CASE).find(rangeHeader.trim())
        ?: return null
    val startStr = match.groupValues[1]
    val endStr = match.groupValues[2]
    val start: Long
    val end: Long
    when {
        startStr.isNotEmpty() && endStr.isNotEmpty() -> {
            start = startStr.toLongOrNull() ?: return null
            end = minOf(endStr.toLongOrNull() ?: return null, lastByte)
        }
        startStr.isNotEmpty() -> {
            start = startStr.toLongOrNull() ?: return null
            end = lastByte
        }
        endStr.isNotEmpty() -> {
            val suffix = endStr.toLongOrNull() ?: return null
            if (suffix <= 0L) return null
            start = (contentLength - suffix).coerceAtLeast(0L)
            end = lastByte
        }
        else -> return null
    }
    if (start < 0L || start > lastByte || end < start) return null
    return ByteRangeRequest(start = start, endInclusive = end, isPartial = true)
}

data class ProxyStreamRegistration(
    val cacheKey: String,
    val animeId: Long?,
    val episodeId: Long?,
    val videoTitle: String,
    val upstreamUrl: String,
    val headers: Headers,
)

class PersistentEpisodeHttpProxy(
    private val store: PersistentEpisodeCacheStore,
    private val client: OkHttpClient,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sessions = ConcurrentHashMap<String, ProxyStreamRegistration>()
    private val lock = Any()

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var port: Int = -1

    fun registerStream(registration: ProxyStreamRegistration): String {
        val activePort = ensureStarted()
        val token = UUID.randomUUID().toString()
        sessions[token] = registration
        store.getOrCreateMeta(
            key = registration.cacheKey,
            animeId = registration.animeId,
            episodeId = registration.episodeId,
            videoTitle = registration.videoTitle,
            sourceUrl = registration.upstreamUrl,
        )
        return "http://127.0.0.1:$activePort/stream/$token"
    }

    fun unregister(proxyUrlOrToken: String) {
        val token = proxyUrlOrToken.substringAfterLast("/stream/", proxyUrlOrToken)
        sessions.remove(token)
    }

    private fun ensureStarted(): Int {
        synchronized(lock) {
            val existing = serverSocket
            if (existing != null && !existing.isClosed && port > 0) {
                return port
            }
            val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
            val socket = ServerSocket(0, 32, loopback)
            serverSocket = socket
            port = socket.localPort
            scope.launch { acceptLoop(socket) }
            return port
        }
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (!socket.isClosed) {
            val clientSocket = runCatching { socket.accept() }.getOrNull() ?: break
            scope.launch { handleConnection(clientSocket) }
        }
    }

    private fun handleConnection(socket: Socket) {
        socket.use { s ->
            runCatching {
                val input = BufferedInputStream(s.getInputStream())
                val output = BufferedOutputStream(s.getOutputStream())
                val requestLines = readHeaderLines(input)
                if (requestLines.isEmpty()) return

                val parts = requestLines.first().split(' ')
                if (parts.size < 2) return
                val method = parts[0].uppercase()
                val path = parts[1].substringBefore('?')
                if (!path.startsWith("/stream/")) {
                    writeSimpleResponse(output, "404 Not Found")
                    return
                }
                val token = path.removePrefix("/stream/")
                val registration = sessions[token] ?: run {
                    writeSimpleResponse(output, "404 Not Found")
                    return
                }

                var rangeHeader: String? = null
                for (i in 1 until requestLines.size) {
                    val line = requestLines[i]
                    if (line.startsWith("Range:", ignoreCase = true)) {
                        rangeHeader = line.substringAfter(':').trim()
                        break
                    }
                }

                var meta = store.getMeta(registration.cacheKey)
                if (meta == null || meta.contentLength <= 0L) {
                    meta = probeUpstreamMetadata(registration) ?: meta
                }
                val totalLength = meta?.contentLength ?: -1L
                val contentType = meta?.contentType?.ifBlank { "video/mp4" } ?: "video/mp4"

                if (totalLength <= 0L) {
                    streamUnboundedFallback(method, registration, rangeHeader, output)
                    return
                }

                val parsedRange = parseHttpByteRangeHeader(rangeHeader, totalLength)
                if (parsedRange == null) {
                    writeSimpleResponse(
                        output,
                        "416 Range Not Satisfiable",
                        extraHeaders = listOf("Content-Range: bytes */$totalLength"),
                    )
                    return
                }

                val sliceLength = parsedRange.endInclusive - parsedRange.start + 1L
                val statusLine = if (parsedRange.isPartial) "206 Partial Content" else "200 OK"
                val headers = buildList {
                    add("HTTP/1.1 $statusLine")
                    add("Content-Type: $contentType")
                    add("Accept-Ranges: bytes")
                    add("Content-Length: $sliceLength")
                    if (parsedRange.isPartial) {
                        add("Content-Range: bytes ${parsedRange.start}-${parsedRange.endInclusive}/$totalLength")
                    }
                    add("Connection: close")
                }
                output.write((headers.joinToString("\r\n") + "\r\n\r\n").toByteArray(Charsets.US_ASCII))
                if (method == "HEAD") {
                    output.flush()
                    return
                }

                streamFromCacheOrUpstream(
                    registration = registration,
                    start = parsedRange.start,
                    endInclusive = parsedRange.endInclusive,
                    output = output,
                )
                output.flush()
            }.onFailure { err ->
                logcat(LogPriority.DEBUG) { "Proxy stream client disconnected: ${err.message}" }
            }
        }
    }

    private fun probeUpstreamMetadata(registration: ProxyStreamRegistration): CachedEpisodeMeta? {
        val probeReq = Request.Builder()
            .url(registration.upstreamUrl)
            .headers(registration.headers)
            .header("Range", "bytes=0-0")
            .build()
        return runCatching {
            client.newCall(probeReq).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 206) return null
                val acceptRanges = resp.code == 206 ||
                    resp.header("Accept-Ranges").equals("bytes", ignoreCase = true)
                val contentRange = resp.header("Content-Range")
                val parsedTotal = contentRange
                    ?.substringAfterLast('/')
                    ?.trim()
                    ?.toLongOrNull()
                    ?: resp.header("Content-Length")?.toLongOrNull()
                    ?: -1L
                val contentType = resp.header("Content-Type")?.substringBefore(';')?.trim() ?: "video/mp4"
                val updated = store.updateStreamInfo(
                    key = registration.cacheKey,
                    contentLength = parsedTotal,
                    contentType = contentType,
                    acceptRanges = acceptRanges,
                )
                // Only read the small 1-byte slice when the server honored 206 Partial Content;
                // a server that ignores Range and returns 200 OK would stream the entire video here.
                if (resp.code == 206) {
                    val buf = ByteArray(16)
                    val read = resp.body.byteStream().read(buf).coerceAtLeast(0)
                    if (read > 0) {
                        store.writeRange(registration.cacheKey, 0L, buf, read)
                    }
                }
                updated
            }
        }.getOrNull()
    }

    private fun streamUnboundedFallback(
        method: String,
        registration: ProxyStreamRegistration,
        rangeHeader: String?,
        output: OutputStream,
    ) {
        val builder = Request.Builder()
            .url(registration.upstreamUrl)
            .headers(registration.headers)
        if (!rangeHeader.isNullOrBlank()) {
            builder.header("Range", rangeHeader)
        }
        client.newCall(builder.build()).execute().use { resp ->
            val status = if (resp.code == 206) "206 Partial Content" else "${resp.code} ${resp.message}"
            val len = resp.header("Content-Length")
            val contentRange = resp.header("Content-Range")
            val contentType = resp.header("Content-Type") ?: "video/mp4"
            val headerBlock = buildString {
                append("HTTP/1.1 ").append(status).append("\r\n")
                append("Content-Type: ").append(contentType).append("\r\n")
                if (len != null) append("Content-Length: ").append(len).append("\r\n")
                if (contentRange != null) append("Content-Range: ").append(contentRange).append("\r\n")
                append("Connection: close\r\n\r\n")
            }
            output.write(headerBlock.toByteArray(Charsets.US_ASCII))
            if (method == "HEAD") {
                output.flush()
                return
            }
            val buf = ByteArray(STREAM_BUFFER_SIZE)
            resp.body.byteStream().use { upstream ->
                while (true) {
                    val read = upstream.read(buf)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                }
            }
            output.flush()
        }
    }

    private fun streamFromCacheOrUpstream(
        registration: ProxyStreamRegistration,
        start: Long,
        endInclusive: Long,
        output: OutputStream,
    ) {
        val buffer = ByteArray(STREAM_BUFFER_SIZE)
        var cursor = start
        while (cursor <= endInclusive) {
            val cachedBytes = store.readCachedSlice(registration.cacheKey, cursor, buffer)
            if (cachedBytes > 0) {
                val toWrite = minOf(cachedBytes.toLong(), endInclusive - cursor + 1L).toInt()
                output.write(buffer, 0, toWrite)
                cursor += toWrite
                continue
            }

            val nextCachedStart = store.findNextCachedStartAfter(registration.cacheKey, cursor)
            val fetchEnd = if (nextCachedStart != null && nextCachedStart <= endInclusive) {
                nextCachedStart - 1L
            } else {
                endInclusive
            }

            val req = Request.Builder()
                .url(registration.upstreamUrl)
                .headers(registration.headers)
                .header("Range", "bytes=$cursor-$fetchEnd")
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 206) {
                    throw java.io.IOException("Upstream HTTP ${resp.code}")
                }
                val stream = resp.body.byteStream()
                var expectedRemaining = fetchEnd - cursor + 1L
                while (expectedRemaining > 0L) {
                    val maxRead = minOf(buffer.size.toLong(), expectedRemaining).toInt()
                    val read = stream.read(buffer, 0, maxRead)
                    if (read <= 0) break
                    store.writeRange(registration.cacheKey, cursor, buffer, read)
                    output.write(buffer, 0, read)
                    cursor += read
                    expectedRemaining -= read
                }
            }
        }
    }

    private fun readHeaderLines(input: InputStream): List<String> {
        val lines = mutableListOf<String>()
        val sb = StringBuilder()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) break
            if (b == '\n'.code) {
                val line = sb.toString().trimEnd('\r')
                sb.setLength(0)
                if (line.isEmpty()) break
                lines.add(line)
            } else {
                sb.append(b.toChar())
            }
            if (prev == '\n'.code && b == '\r'.code) continue
            prev = b
        }
        return lines
    }

    private fun writeSimpleResponse(
        output: OutputStream,
        status: String,
        extraHeaders: List<String> = emptyList(),
    ) {
        val text = buildString {
            append("HTTP/1.1 ").append(status).append("\r\n")
            for (h in extraHeaders) append(h).append("\r\n")
            append("Content-Length: 0\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(text.toByteArray(Charsets.US_ASCII))
        output.flush()
    }

    companion object {
        private const val STREAM_BUFFER_SIZE = 64 * 1024
    }
}

object PersistentEpisodeCacheRuntime {
    val store: PersistentEpisodeCacheStore by lazy {
        val app = Injekt.get<Application>()
        PersistentEpisodeCacheStore(PersistentEpisodeCacheStore.defaultDirectory(app))
    }

    val proxy: PersistentEpisodeHttpProxy by lazy {
        val client = Injekt.get<eu.kanade.tachiyomi.network.NetworkHelper>().client
        PersistentEpisodeHttpProxy(store = store, client = client)
    }
}
