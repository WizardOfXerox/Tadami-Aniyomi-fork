package eu.kanade.tachiyomi.data.download.anime.turbo

import com.sun.net.httpserver.HttpServer
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.data.download.anime.model.AnimeDownload
import eu.kanade.tachiyomi.ui.download.DownloadQueueUiMapper
import eu.kanade.tachiyomi.ui.download.anime.AnimeDownloadHeaderItem
import eu.kanade.tachiyomi.ui.download.anime.AnimeDownloadItem
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import okhttp3.Headers
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.items.episode.model.Episode
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger

class TurboDownloadManagerTest {

    private fun testAnimeDownload(episodeId: Long = 101L): AnimeDownload {
        val source = mockk<AnimeHttpSource>(relaxed = true) {
            every { id } returns 999L
            every { name } returns "TestSource"
            every { baseUrl } returns "http://127.0.0.1"
            every { lang } returns "en"
        }
        val anime = Anime.create().copy(id = 1L, source = 999L, title = "Test Anime")
        val episode = Episode.create().copy(id = episodeId, animeId = 1L, name = "Ep 1")
        return AnimeDownload(source = source, anime = anime, episode = episode)
    }

    @Test
    fun `computeSegments partitions exact contiguous byte ranges`() {
        val total = 10_000_003L
        val segments = SegmentedDownloadPlanner.computeSegments(
            totalLength = total,
            requestedConnections = 4,
            minChunkSizeBytes = 512L * 1024L,
        )

        assertEquals(4, segments.size)
        assertEquals(0L, segments.first().start)
        assertEquals(total - 1L, segments.last().endInclusive)
        assertEquals(total, segments.sumOf { it.totalBytes })

        for (i in 0 until segments.size - 1) {
            assertEquals(segments[i].endInclusive + 1L, segments[i + 1].start)
        }
    }

    @Test
    fun `computeSegments caps connections on small payloads using minChunkSizeBytes`() {
        val total = 1_200_000L
        val segments = SegmentedDownloadPlanner.computeSegments(
            totalLength = total,
            requestedConnections = 8,
            minChunkSizeBytes = 512L * 1024L,
        )

        assertEquals(2, segments.size)
        assertEquals(total, segments.sumOf { it.totalBytes })
    }

    @Test
    fun `checkpoint encode decode roundtrips and validates etag and length`() {
        val initial = SegmentedDownloadPlanner.buildInitialCheckpoint(
            url = "https://cdn.example.com/ep01.mp4",
            totalLength = 8_000_000L,
            requestedConnections = 4,
            etag = "\"abc-123\"",
            lastModified = "Wed, 01 Jan 2026 00:00:00 GMT",
            acceptRanges = true,
        )
        val progressed = initial.copy(
            segments = initial.segments.mapIndexed { idx, seg ->
                if (idx == 0) seg.copy(downloaded = seg.totalBytes) else seg.copy(downloaded = 123_456L)
            },
        )

        val encoded = SegmentedDownloadPlanner.encodeCheckpoint(progressed)
        val decoded = SegmentedDownloadPlanner.decodeCheckpoint(encoded)

        assertNotNull(decoded)
        assertEquals(progressed.totalDownloaded(), decoded!!.totalDownloaded())
        assertTrue(
            decoded.isCompatibleWith(
                url = "https://cdn.example.com/ep01.mp4",
                totalLength = 8_000_000L,
                etag = "\"abc-123\"",
                lastModified = "Wed, 01 Jan 2026 00:00:00 GMT",
            ),
        )
        assertFalse(
            decoded.isCompatibleWith(
                url = "https://cdn.example.com/ep01.mp4",
                totalLength = 8_000_000L,
                etag = "\"changed-999\"",
                lastModified = null,
            ),
        )
        assertFalse(
            decoded.isCompatibleWith(
                url = "https://cdn.example.com/ep01.mp4",
                totalLength = 9_000_000L,
                etag = "\"abc-123\"",
                lastModified = null,
            ),
        )
    }

    @Test
    fun `checkpoint progress helpers compute parts percent and ETA cleanly`() {
        val cp = SegmentedCheckpoint(
            url = "https://cdn.example.com/ep.mp4",
            totalLength = 4_000_000L,
            segments = listOf(
                ByteRangeSegment(0, 0L, 999_999L, downloaded = 1_000_000L),
                ByteRangeSegment(1, 1_000_000L, 1_999_999L, downloaded = 500_000L),
                ByteRangeSegment(2, 2_000_000L, 2_999_999L, downloaded = 0L),
                ByteRangeSegment(3, 3_000_000L, 3_999_999L, downloaded = 500_000L),
            ),
        )

        assertEquals(2_000_000L, cp.totalDownloaded())
        assertEquals(2_000_000L, cp.remainingBytes())
        assertEquals(50, cp.progressPercent())
        assertFalse(cp.isComplete())
        assertEquals(listOf(1.0f, 0.5f, 0.0f, 0.5f), cp.partFractions())
        assertEquals(4L, SegmentedDownloadPlanner.computeEtaSeconds(cp.totalDownloaded(), cp.totalLength, 500_000L))
        assertNull(SegmentedDownloadPlanner.computeEtaSeconds(cp.totalDownloaded(), cp.totalLength, 0L))
    }

    @Test
    fun `hls parser resolves master playlist and rewrites local media playlist preserving AES-128 key`() {
        val masterText = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
            low/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=4200000,RESOLUTION=1920x1080
            high/index.m3u8
        """.trimIndent()

        val parsedMaster = HlsPlaylistParser.parse("https://cdn.example.com/stream/master.m3u8", masterText)
        assertTrue(parsedMaster is ParsedHlsPlaylist.Master)
        assertEquals(
            "https://cdn.example.com/stream/high/index.m3u8",
            (parsedMaster as ParsedHlsPlaylist.Master).bestVariantUrl,
        )

        val mediaText = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:6
            #EXT-X-MEDIA-SEQUENCE:0
            #EXT-X-KEY:METHOD=AES-128,URI="../keys/ep1.key",IV=0x00000000000000000000000000000001
            #EXTINF:5.5,part1
            seg0.ts
            #EXTINF:6.0,part2
            /absolute/seg1.ts
            #EXT-X-ENDLIST
        """.trimIndent()

        val parsedMedia = HlsPlaylistParser.parse("https://cdn.example.com/stream/high/index.m3u8", mediaText)
        assertTrue(parsedMedia is ParsedHlsPlaylist.Media)
        val playlist = (parsedMedia as ParsedHlsPlaylist.Media).playlist
        assertNull(playlist.unsupportedReason)
        assertEquals(2, playlist.segments.size)
        assertEquals("https://cdn.example.com/stream/high/seg0.ts", playlist.segments[0].url)
        assertEquals("https://cdn.example.com/absolute/seg1.ts", playlist.segments[1].url)
        assertEquals("https://cdn.example.com/stream/keys/ep1.key", playlist.segments[0].key?.uri)

        val localManifest = HlsPlaylistParser.buildLocalMediaPlaylist(
            playlist = playlist,
            segmentFileNames = listOf("seg_00000.ts", "seg_00001.ts"),
            keyFileMap = mapOf("https://cdn.example.com/stream/keys/ep1.key" to "key_0.bin"),
        )
        assertTrue(localManifest.contains("URI=\"key_0.bin\",IV=0x00000000000000000000000000000001"))
        assertTrue(localManifest.contains("seg_00000.ts"))
        assertTrue(localManifest.contains("seg_00001.ts"))
        assertTrue(localManifest.trimEnd().endsWith("#EXT-X-ENDLIST"))
    }

    @Test
    fun `hls parser marks live streams without ENDLIST for safe ffmpeg fallback`() {
        val liveM3u8 = """
            #EXTM3U
            #EXT-X-TARGETDURATION:4
            #EXTINF:4.0,
            chunk1.ts
        """.trimIndent()

        val parsed = HlsPlaylistParser.parse("https://cdn.example.com/live.m3u8", liveM3u8) as ParsedHlsPlaylist.Media
        assertNotNull(parsed.playlist.unsupportedReason)
        assertTrue(parsed.playlist.unsupportedReason!!.contains("ENDLIST"))
    }

    @Test
    fun `bandwidth throttle permits disabled zero limit without delay`() = runBlocking {
        val unlimited = BandwidthThrottle(0)
        assertFalse(unlimited.isEnabled)
        unlimited.acquire(1_048_576)

        val limited = BandwidthThrottle(512)
        assertTrue(limited.isEnabled)
        limited.acquire(1024)
    }

    @Test
    fun `http range segmented downloader merges multi-connection ranges and resumes cleanly`(@TempDir tempDir: Path) = runBlocking {
        // 3 MiB deterministic payload so default 512 KiB min chunk allows 4 connections cleanly
        val payload = ByteArray(3 * 1024 * 1024) { idx -> ((idx * 31 + 7) and 0xFF).toByte() }
        val rangeCalls = AtomicInteger(0)

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/video.mp4") { ex ->
            ex.responseHeaders.add("Accept-Ranges", "bytes")
            ex.responseHeaders.add("ETag", "\"v1\"")
            if (ex.requestMethod.equals("HEAD", ignoreCase = true)) {
                ex.responseHeaders.add("Content-Length", payload.size.toString())
                ex.sendResponseHeaders(200, -1)
                ex.close()
                return@createContext
            }
            val rangeHeader = ex.requestHeaders.getFirst("Range")
            if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                rangeCalls.incrementAndGet()
                val bounds = rangeHeader.removePrefix("bytes=").split("-")
                val start = bounds[0].toInt()
                val end = bounds[1].toInt().coerceAtMost(payload.size - 1)
                val slice = payload.copyOfRange(start, end + 1)
                ex.responseHeaders.add("Content-Range", "bytes $start-$end/${payload.size}")
                ex.sendResponseHeaders(206, slice.size.toLong())
                ex.responseBody.use { it.write(slice) }
            } else {
                ex.sendResponseHeaders(200, payload.size.toLong())
                ex.responseBody.use { it.write(payload) }
            }
        }
        server.start()
        try {
            val port = server.address.port
            val url = "http://127.0.0.1:$port/video.mp4"
            val stagingDir = File(tempDir.toFile(), "ep1")
            val downloader = HttpRangeSegmentedDownloader(OkHttpClient())
            val download = testAnimeDownload()

            val resultFile = downloader.download(
                download = download,
                url = url,
                headers = Headers.headersOf(),
                stagingDir = stagingDir,
                connections = 4,
                speedLimitKiBPerSec = 0,
                resumable = true,
            )

            assertArrayEquals(payload, resultFile.readBytes())
            assertTrue(rangeCalls.get() >= 4, "Expected parallel range requests, got ${rangeCalls.get()}")
            assertEquals(payload.size.toLong(), download.downloadedBytes)
            assertEquals(4, download.partProgress.size)
            assertTrue(download.partProgress.all { it == 1f })

            // Subsequent call with resumable=true skips network requests by hitting completed checkpoint
            val callsBeforeResume = rangeCalls.get()
            downloader.download(
                download = download,
                url = url,
                headers = Headers.headersOf(),
                stagingDir = stagingDir,
                connections = 4,
                speedLimitKiBPerSec = 0,
                resumable = true,
            )
            // HEAD/probe might run once if needed, but 0 full segment calls
            assertTrue(rangeCalls.get() - callsBeforeResume <= 1)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `hls segmented downloader fetches segments concurrently and rewrites local m3u8`(@TempDir tempDir: Path) = runBlocking {
        val seg0 = ByteArray(1024) { 0x11 }
        val seg1 = ByteArray(1024) { 0x22 }
        val seg2 = ByteArray(1024) { 0x33 }

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/index.m3u8") { ex ->
            val m3u8 = """
                #EXTM3U
                #EXT-X-TARGETDURATION:6
                #EXTINF:5.0,
                seg0.ts
                #EXTINF:5.0,
                seg1.ts
                #EXTINF:5.0,
                seg2.ts
                #EXT-X-ENDLIST
            """.trimIndent().toByteArray()
            ex.sendResponseHeaders(200, m3u8.size.toLong())
            ex.responseBody.use { it.write(m3u8) }
        }
        server.createContext("/seg0.ts") { ex ->
            ex.sendResponseHeaders(200, seg0.size.toLong())
            ex.responseBody.use { it.write(seg0) }
        }
        server.createContext("/seg1.ts") { ex ->
            ex.sendResponseHeaders(200, seg1.size.toLong())
            ex.responseBody.use { it.write(seg1) }
        }
        server.createContext("/seg2.ts") { ex ->
            ex.sendResponseHeaders(200, seg2.size.toLong())
            ex.responseBody.use { it.write(seg2) }
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/index.m3u8"
            val stagingDir = File(tempDir.toFile(), "hls_ep")
            val downloader = HlsSegmentedDownloader(OkHttpClient())
            val download = testAnimeDownload(202L)

            val localM3u8 = downloader.downloadToLocalPlaylist(
                download = download,
                manifestUrl = url,
                headers = Headers.headersOf(),
                stagingDir = stagingDir,
                concurrency = 3,
                speedLimitKiBPerSec = 0,
                resumable = true,
            )

            assertTrue(localM3u8.exists())
            val hlsDir = localM3u8.parentFile!!
            assertArrayEquals(seg0, File(hlsDir, "seg_00000.ts").readBytes())
            assertArrayEquals(seg1, File(hlsDir, "seg_00001.ts").readBytes())
            assertArrayEquals(seg2, File(hlsDir, "seg_00002.ts").readBytes())
            assertTrue(localM3u8.readText().contains("seg_00002.ts"))
            assertEquals(3072L, download.downloadedBytes)
        } finally {
            server.stop(0)
        }
    }
}
