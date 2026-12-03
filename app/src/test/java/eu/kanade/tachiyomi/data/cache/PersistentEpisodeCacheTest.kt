package eu.kanade.tachiyomi.data.cache

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger

class PersistentEpisodeCacheTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `mergeByteRanges collapses adjacent and overlapping intervals`() {
        val merged = mergeByteRanges(
            listOf(
                CachedByteRange(200, 299),
                CachedByteRange(0, 99),
                CachedByteRange(100, 150),
                CachedByteRange(140, 200),
                CachedByteRange(500, 599),
            ),
        )
        assertEquals(
            listOf(
                CachedByteRange(0, 299),
                CachedByteRange(500, 599),
            ),
            merged,
        )
    }

    @Test
    fun `computeMissingRanges finds only uncached gaps`() {
        val missing = computeMissingRanges(
            contentLength = 1000L,
            cachedRanges = listOf(
                CachedByteRange(0, 199),
                CachedByteRange(500, 699),
            ),
        )
        assertEquals(
            listOf(
                CachedByteRange(200, 499),
                CachedByteRange(700, 999),
            ),
            missing,
        )
        assertFalse(isEpisodeFullyCached(1000L, listOf(CachedByteRange(0, 199))))
        assertTrue(isEpisodeFullyCached(1000L, listOf(CachedByteRange(0, 999))))
    }

    @Test
    fun `store evicts expired entries and enforces max episodes LRU`() {
        val store = PersistentEpisodeCacheStore(tempFolder.newFolder("cache"))
        val now = 10_000_000L
        store.getOrCreateMeta("ep_old", 1L, 1L, "1080p", "http://a", nowMs = now - 30 * 3_600_000L)
        store.writeRange("ep_old", 0L, byteArrayOf(1, 2, 3), 3, nowMs = now - 30 * 3_600_000L)

        store.getOrCreateMeta("ep_lru_1", 1L, 2L, "1080p", "http://b", nowMs = now - 2_000L)
        store.writeRange("ep_lru_1", 0L, byteArrayOf(4, 5, 6), 3, nowMs = now - 2_000L)

        store.getOrCreateMeta("ep_lru_2", 1L, 3L, "1080p", "http://c", nowMs = now - 1_000L)
        store.writeRange("ep_lru_2", 0L, byteArrayOf(7, 8, 9), 3, nowMs = now - 1_000L)

        store.getOrCreateMeta("ep_newest", 1L, 4L, "1080p", "http://d", nowMs = now)
        store.writeRange("ep_newest", 0L, byteArrayOf(10, 11, 12), 3, nowMs = now)

        store.evictExpiredAndExcess(retentionHours = 24, maxEpisodes = 2, nowMs = now)

        assertNull(store.getMeta("ep_old"))
        assertNull(store.getMeta("ep_lru_1"))
        assertNotNull(store.getMeta("ep_lru_2"))
        assertNotNull(store.getMeta("ep_newest"))
        assertEquals(2, store.stats().episodeCount)
        assertEquals(6L, store.stats().totalBytes)
    }

    @Test
    fun `proxy serves cached slice without upstream fetch and fills missing gaps`() {
        val payload = ByteArray(1024) { (it % 251).toByte() }
        val upstreamRequests = AtomicInteger(0)
        val serverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        val upstreamServer = ServerSocket(0, 8, loopback)
        val serverJob = serverScope.launch {
            while (!upstreamServer.isClosed) {
                val clientSocket = runCatching { upstreamServer.accept() }.getOrNull() ?: break
                launch {
                    clientSocket.use { sock ->
                        val input = BufferedInputStream(sock.getInputStream())
                        val sb = StringBuilder()
                        val lines = mutableListOf<String>()
                        while (true) {
                            val b = input.read()
                            if (b == -1) break
                            if (b == '\n'.code) {
                                val l = sb.toString().trimEnd('\r')
                                sb.setLength(0)
                                if (l.isEmpty()) break
                                lines.add(l)
                            } else {
                                sb.append(b.toChar())
                            }
                        }
                        if (lines.isEmpty()) return@launch
                        val rangeHeader = lines.firstOrNull { it.startsWith("Range:", ignoreCase = true) }
                            ?.substringAfter(':')
                            ?.trim()
                        val reqRange = parseHttpByteRangeHeader(rangeHeader, payload.size.toLong())
                            ?: ByteRangeRequest(0, payload.lastIndex.toLong(), false)
                        upstreamRequests.incrementAndGet()
                        val slice = payload.copyOfRange(reqRange.start.toInt(), reqRange.endInclusive.toInt() + 1)
                        val headers = if (reqRange.isPartial) {
                            "HTTP/1.1 206 Partial Content\r\n" +
                                "Accept-Ranges: bytes\r\n" +
                                "Content-Type: video/mp4\r\n" +
                                "Content-Length: ${slice.size}\r\n" +
                                "Content-Range: bytes ${reqRange.start}-${reqRange.endInclusive}/${payload.size}\r\n" +
                                "Connection: close\r\n\r\n"
                        } else {
                            "HTTP/1.1 200 OK\r\n" +
                                "Accept-Ranges: bytes\r\n" +
                                "Content-Type: video/mp4\r\n" +
                                "Content-Length: ${slice.size}\r\n" +
                                "Connection: close\r\n\r\n"
                        }
                        sock.getOutputStream().write(headers.toByteArray(Charsets.US_ASCII))
                        sock.getOutputStream().write(slice)
                        sock.getOutputStream().flush()
                    }
                }
            }
        }

        try {
            val store = PersistentEpisodeCacheStore(tempFolder.newFolder("proxy_cache"))
            val httpClient = OkHttpClient()
            val proxy = PersistentEpisodeHttpProxy(store, httpClient)
            val key = computePersistentEpisodeCacheKey(10L, 20L, "1080p", "http://example/v.mp4")
            // Pre-populate first 256 bytes in cache
            store.getOrCreateMeta(key, 10L, 20L, "1080p", "http://127.0.0.1:${upstreamServer.localPort}/v.mp4")
            store.updateStreamInfo(key, payload.size.toLong(), "video/mp4", acceptRanges = true)
            store.writeRange(key, 0L, payload.copyOfRange(0, 256), 256)

            val proxyUrl = proxy.registerStream(
                ProxyStreamRegistration(
                    cacheKey = key,
                    animeId = 10L,
                    episodeId = 20L,
                    videoTitle = "1080p",
                    upstreamUrl = "http://127.0.0.1:${upstreamServer.localPort}/v.mp4",
                    headers = Headers.headersOf(),
                ),
            )

            // Read 0..255 from proxy -> served entirely from disk cache (0 upstream calls!)
            httpClient.newCall(Request.Builder().url(proxyUrl).header("Range", "bytes=0-255").build())
                .execute().use { resp ->
                    assertEquals(206, resp.code)
                    assertArrayEquals(payload.copyOfRange(0, 256), resp.body.bytes())
                }
            assertEquals(0, upstreamRequests.get())

            // Read full 0..1023 -> fetches missing 256..1023 once and persists entire file
            httpClient.newCall(Request.Builder().url(proxyUrl).build()).execute().use { resp ->
                assertEquals(200, resp.code)
                assertArrayEquals(payload, resp.body.bytes())
            }
            assertEquals(1, upstreamRequests.get())
            assertTrue(isEpisodeFullyCached(payload.size.toLong(), store.getMeta(key)!!.ranges))

            // Second full read -> 0 additional upstream requests!
            httpClient.newCall(Request.Builder().url(proxyUrl).build()).execute().use { resp ->
                assertEquals(200, resp.code)
                assertArrayEquals(payload, resp.body.bytes())
            }
            assertEquals(1, upstreamRequests.get())
            proxy.unregister(proxyUrl)
        } finally {
            serverJob.cancel()
            upstreamServer.close()
        }
    }
}
