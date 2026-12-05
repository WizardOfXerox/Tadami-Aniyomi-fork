package eu.kanade.tachiyomi.data.cast

import android.content.Context
import android.net.ConnectivityManager
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight HTTP/1.1 LAN media proxy that serves local files or proxies protected
 * upstream HTTP streams (injecting source cookies, Referer, and custom headers) so
 * DLNA/UPnP renderers can stream them over standard HTTP with Range support.
 */
class LocalCastMediaProxy(
    private val network: NetworkHelper = Injekt.get(),
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private val executor = Executors.newCachedThreadPool()

    private var activeToken: String = UUID.randomUUID().toString()
    private var targetUri: String? = null
    private var targetHeaders: Map<String, String> = emptyMap()
    private var mimeType: String = "video/mp4"

    private val streamClient: OkHttpClient by lazy {
        network.client.newBuilder().build()
    }

    @Synchronized
    fun startForStream(
        context: Context,
        streamUri: String,
        headers: Map<String, String> = emptyMap(),
        contentType: String = "video/mp4",
    ): String {
        targetUri = streamUri
        targetHeaders = headers
        mimeType = contentType
        activeToken = UUID.randomUUID().toString().replace("-", "")

        if (!running.get()) {
            val ss = ServerSocket(0)
            serverSocket = ss
            running.set(true)
            executor.submit { acceptLoop(ss) }
        }

        val port = serverSocket?.localPort ?: 0
        val ip = findLanIpv4Address(context) ?: "127.0.0.1"
        val ext = when {
            streamUri.contains(".m3u8", ignoreCase = true) -> "m3u8"
            streamUri.contains(".mkv", ignoreCase = true) -> "mkv"
            streamUri.contains(".webm", ignoreCase = true) -> "webm"
            else -> "mp4"
        }
        return "http://$ip:$port/cast/$activeToken.$ext"
    }

    @Synchronized
    fun stop() {
        running.set(false)
        targetUri = null
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun acceptLoop(ss: ServerSocket) {
        while (running.get() && !ss.isClosed) {
            val client = runCatching { ss.accept() }.getOrNull() ?: break
            executor.submit { handleClient(client) }
        }
    }

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            val input = BufferedInputStream(client.getInputStream())
            val output = BufferedOutputStream(client.getOutputStream())
            val requestHeaders = readHttpRequestHeaders(input) ?: return
            val requestLine = requestHeaders.firstOrNull() ?: return
            val parts = requestLine.split(' ')
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val path = parts[1]

            if (!path.contains(activeToken)) {
                output.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray())
                output.flush()
                return
            }

            val rangeHeader = requestHeaders.drop(1)
                .firstOrNull { it.startsWith("Range:", ignoreCase = true) }
                ?.substringAfter(':')
                ?.trim()

            val uri = targetUri ?: return
            if (uri.startsWith("file://") || uri.startsWith("/")) {
                serveLocalFile(File(uri.removePrefix("file://")), rangeHeader, method == "HEAD", output)
            } else {
                proxyRemoteHttp(uri, rangeHeader, method == "HEAD", output)
            }
        }
    }

    private fun serveLocalFile(
        file: File,
        rangeHeader: String?,
        headOnly: Boolean,
        output: BufferedOutputStream,
    ) {
        if (!file.exists() || !file.isFile) {
            output.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray())
            output.flush()
            return
        }
        val length = file.length()
        val range = parseByteRange(rangeHeader, length)
        val statusLine = if (range != null) "HTTP/1.1 206 Partial Content" else "HTTP/1.1 200 OK"
        val start = range?.first ?: 0L
        val end = range?.second ?: (length - 1).coerceAtLeast(0L)
        val contentLen = if (length == 0L) 0L else (end - start + 1)

        val headers = buildString {
            append("$statusLine\r\n")
            append("Content-Type: $mimeType\r\n")
            append("Accept-Ranges: bytes\r\n")
            append("Content-Length: $contentLen\r\n")
            if (range != null) {
                append("Content-Range: bytes $start-$end/$length\r\n")
            }
            append("Connection: close\r\n\r\n")
        }
        output.write(headers.toByteArray())
        if (!headOnly && contentLen > 0) {
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(start)
                val buf = ByteArray(64 * 1024)
                var remaining = contentLen
                while (remaining > 0) {
                    val toRead = minOf(buf.size.toLong(), remaining).toInt()
                    val read = raf.read(buf, 0, toRead)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                    remaining -= read
                }
            }
        }
        output.flush()
    }

    private fun proxyRemoteHttp(
        url: String,
        rangeHeader: String?,
        headOnly: Boolean,
        output: BufferedOutputStream,
    ) {
        val builder = Request.Builder().url(url)
        if (headOnly) builder.head() else builder.get()
        val headerBuilder = Headers.Builder()
        targetHeaders.forEach { (k, v) -> headerBuilder.addUnsafeNonAscii(k, v) }
        if (!rangeHeader.isNullOrBlank()) {
            headerBuilder.set("Range", rangeHeader)
        }
        builder.headers(headerBuilder.build())

        val response = runCatching { streamClient.newCall(builder.build()).execute() }.getOrNull()
        if (response == null) {
            output.write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n".toByteArray())
            output.flush()
            return
        }
        response.use { resp ->
            val code = resp.code
            val contentType = resp.header("Content-Type") ?: mimeType
            val contentLength = resp.header("Content-Length")
            val contentRange = resp.header("Content-Range")
            val headerBlock = buildString {
                append("HTTP/1.1 $code ${resp.message.ifBlank { "OK" }}\r\n")
                append("Content-Type: $contentType\r\n")
                append("Accept-Ranges: bytes\r\n")
                if (contentLength != null) append("Content-Length: $contentLength\r\n")
                if (contentRange != null) append("Content-Range: $contentRange\r\n")
                append("Connection: close\r\n\r\n")
            }
            output.write(headerBlock.toByteArray())
            if (!headOnly) {
                val stream = resp.body.byteStream()
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                }
            }
            output.flush()
        }
    }

    private fun readHttpRequestHeaders(input: BufferedInputStream): List<String>? {
        val lines = mutableListOf<String>()
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) break
            if (b == '\n'.code) {
                val line = sb.toString().trimEnd('\r')
                sb.clear()
                if (line.isEmpty()) break
                lines.add(line)
                if (lines.size > 64) break
            } else {
                sb.append(b.toChar())
            }
        }
        return lines.takeIf { it.isNotEmpty() }
    }

    private fun parseByteRange(rangeHeader: String?, totalLength: Long): Pair<Long, Long>? {
        if (rangeHeader.isNullOrBlank() || totalLength <= 0L) return null
        val match = Regex("""bytes=(\d+)-(\d*)""", RegexOption.IGNORE_CASE).find(rangeHeader) ?: return null
        val start = match.groupValues[1].toLongOrNull()?.coerceIn(0L, totalLength - 1) ?: return null
        val endRaw = match.groupValues[2].toLongOrNull()
        val end = (endRaw ?: (totalLength - 1)).coerceIn(start, totalLength - 1)
        return start to end
    }

    private fun findLanIpv4Address(context: Context): String? {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val linkProps = cm?.getLinkProperties(cm.activeNetwork)
        val linkAddr = linkProps?.linkAddresses
            ?.map { it.address }
            ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress && it.isSiteLocalAddress }
        if (linkAddr != null) return linkAddr.hostAddress

        return runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && !it.isLoopbackAddress && it.isSiteLocalAddress }
                ?.hostAddress
        }.getOrNull()
    }
}
