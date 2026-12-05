package eu.kanade.tachiyomi.data.download.anime.turbo

import eu.kanade.tachiyomi.data.download.anime.model.AnimeDownload
import eu.kanade.tachiyomi.data.download.engine.DownloadSection
import eu.kanade.tachiyomi.data.download.engine.DownloadTelemetryEmitter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * 1DM-style concurrent VOD HLS (`.m3u8`) segment downloader.
 *
 * Pre-fetches media segments (plus optional `#EXT-X-MAP` init & AES-128 `#EXT-X-KEY` files)
 * across `N` concurrent OkHttp workers, supports pause/resume via on-disk completed segment files,
 * and writes a local `local.m3u8` for fast offline FFmpeg remuxing.
 *
 * Unsupported playlists (live streams without `#EXT-X-ENDLIST`, `SAMPLE-AES`, byte-range playlists)
 * raise [FallbackToFFmpegException] so the standard FFmpeg downloader handles them seamlessly.
 */
class HlsSegmentedDownloader(
    private val client: OkHttpClient,
    private val telemetryEmitter: DownloadTelemetryEmitter = DownloadTelemetryEmitter.NOOP,
) {

    suspend fun downloadToLocalPlaylist(
        download: AnimeDownload,
        manifestUrl: String,
        headers: Headers,
        stagingDir: File,
        concurrency: Int,
        speedLimitKiBPerSec: Int,
        resumable: Boolean,
    ): File = withContext(Dispatchers.IO) {
        val mediaPlaylist = resolveMediaPlaylist(manifestUrl, headers)
        mediaPlaylist.unsupportedReason?.let { reason ->
            throw FallbackToFFmpegException(reason)
        }

        val hlsDir = File(stagingDir, HLS_SUBDIR_NAME).apply { mkdirs() }
        val urlMarker = File(hlsDir, MANIFEST_MARKER_FILE)
        val prevUrl = if (urlMarker.exists()) runCatching { urlMarker.readText() }.getOrNull() else null
        if (!resumable || (prevUrl != null && prevUrl != manifestUrl)) {
            hlsDir.listFiles()?.forEach { it.delete() }
        }
        urlMarker.writeText(manifestUrl)

        val segments = mediaPlaylist.segments
        val totalSegments = segments.size
        val workerCount = concurrency.coerceIn(1, minOf(12, totalSegments))

        // Download unique encryption keys & fMP4 init maps first
        val uniqueKeyUris = segments.mapNotNull { it.key?.uri }.distinct()
        val keyFileMap = mutableMapOf<String, String>()
        uniqueKeyUris.forEachIndexed { idx, keyUri ->
            val fileName = "key_$idx.bin"
            val dest = File(hlsDir, fileName)
            if (!dest.exists() || dest.length() == 0L) {
                downloadSmallFile(keyUri, headers, dest)
            }
            keyFileMap[keyUri] = fileName
        }

        val uniqueMapUris = segments.mapNotNull { it.mapUri }.distinct()
        val initFileMap = mutableMapOf<String, String>()
        uniqueMapUris.forEachIndexed { idx, mapUri ->
            val fileName = "init_$idx.mp4"
            val dest = File(hlsDir, fileName)
            if (!dest.exists() || dest.length() == 0L) {
                downloadSmallFile(mapUri, headers, dest)
            }
            initFileMap[mapUri] = fileName
        }

        val segmentFileNames = segments.mapIndexed { idx, _ -> "seg_${idx.toString().padStart(5, '0')}.ts" }
        val completedFlags = BooleanArray(totalSegments) { idx ->
            val file = File(hlsDir, segmentFileNames[idx])
            file.exists() && file.length() > 0L
        }

        val initialBytes = segments.indices.sumOf { idx ->
            if (completedFlags[idx]) File(hlsDir, segmentFileNames[idx]).length() else 0L
        }
        val totalDownloadedBytes = AtomicLong(initialBytes)
        val completedCount = AtomicInteger(completedFlags.count { it })
        val activeWorkers = AtomicInteger(0)
        val throttle = BandwidthThrottle(speedLimitKiBPerSec)

        // Expose logical multi-segment progress bars in the queue card (up to 12 buckets)
        val bucketCount = minOf(workerCount.coerceAtLeast(2), 12)
        download.turboModeLabel = "HLS ${workerCount}x"

        fun computePartFractions(): List<Float> {
            val fractions = ArrayList<Float>(bucketCount)
            for (b in 0 until bucketCount) {
                val startIdx = (b * totalSegments) / bucketCount
                val endIdx = ((b + 1) * totalSegments) / bucketCount
                if (endIdx <= startIdx) {
                    fractions.add(1f)
                } else {
                    var done = 0
                    for (i in startIdx until endIdx) {
                        if (completedFlags[i]) done++
                    }
                    fractions.add((done.toFloat() / (endIdx - startIdx).toFloat()).coerceIn(0f, 1f))
                }
            }
            return fractions
        }

        var lastSampleBytes = initialBytes
        var lastSampleTimeMs = System.currentTimeMillis()
        var currentSpeedBps = 0L

        fun publishProgress() {
            val done = completedCount.get().coerceIn(0, totalSegments)
            val bytes = totalDownloadedBytes.get()
            val now = System.currentTimeMillis()
            val elapsed = now - lastSampleTimeMs
            if (elapsed >= 250L) {
                val delta = (bytes - lastSampleBytes).coerceAtLeast(0L)
                currentSpeedBps = (delta * 1000L) / elapsed
                lastSampleBytes = bytes
                lastSampleTimeMs = now
            }
            val estimatedTotal = if (done > 0 && bytes > 0L) {
                (bytes * totalSegments) / done
            } else {
                0L
            }
            // Reserve 95..100% for local FFmpeg MKV remux step
            val pct = ((done * 95L) / totalSegments.coerceAtLeast(1)).toInt().coerceIn(0, 95)

            download.downloadedBytes = bytes
            download.estimatedTotalBytes = maxOf(estimatedTotal, bytes)
            download.progress = pct
            download.currentSpeedBytesPerSecond = currentSpeedBps
            download.partProgress = computePartFractions()
            download.activeConnections = activeWorkers.get().coerceAtLeast(0)

            if (bytes > 0L) {
                telemetryEmitter.record(
                    section = DownloadSection.ANIME,
                    downloadKey = download.episode.id.toString(),
                    bytesDownloaded = bytes,
                    bytesTotal = download.estimatedTotalBytes,
                    timestampMs = now,
                )
            }
        }

        try {
            publishProgress()
            val semaphore = Semaphore(workerCount)
            coroutineScope {
                val reporterJob = launch {
                    while (isActive) {
                        delay(350L)
                        publishProgress()
                    }
                }
                try {
                    val jobs = segments.mapIndexed { idx, segment ->
                        launch(Dispatchers.IO) {
                            if (completedFlags[idx]) return@launch
                            semaphore.withPermit {
                                val targetFile = File(hlsDir, segmentFileNames[idx])
                                val partFile = File(hlsDir, "${segmentFileNames[idx]}.part")
                                downloadSegmentWithRetry(
                                    url = segment.url,
                                    headers = headers,
                                    partFile = partFile,
                                    targetFile = targetFile,
                                    throttle = throttle,
                                    totalDownloadedBytes = totalDownloadedBytes,
                                    activeWorkers = activeWorkers,
                                )
                                completedFlags[idx] = true
                                completedCount.incrementAndGet()
                            }
                        }
                    }
                    jobs.forEach { it.join() }
                } finally {
                    reporterJob.cancel()
                }
            }

            publishProgress()
            val localPlaylistFile = File(hlsDir, LOCAL_PLAYLIST_NAME)
            val playlistText = HlsPlaylistParser.buildLocalMediaPlaylist(
                playlist = mediaPlaylist,
                segmentFileNames = segmentFileNames,
                initFileMap = initFileMap,
                keyFileMap = keyFileMap,
            )
            localPlaylistFile.writeText(playlistText)
            download.activeConnections = 0
            localPlaylistFile
        } catch (e: Throwable) {
            withContext(NonCancellable) {
                activeWorkers.set(0)
                download.activeConnections = 0
                download.currentSpeedBytesPerSecond = 0L
                download.partProgress = computePartFractions()
            }
            if (e is CancellationException) throw e
            throw e
        }
    }

    private suspend fun downloadSegmentWithRetry(
        url: String,
        headers: Headers,
        partFile: File,
        targetFile: File,
        throttle: BandwidthThrottle,
        totalDownloadedBytes: AtomicLong,
        activeWorkers: AtomicInteger,
    ) {
        var lastError: Throwable? = null
        for (attempt in 0 until MAX_SEGMENT_RETRIES) {
            var writtenThisAttempt = 0L
            try {
                partFile.delete()
                val req = Request.Builder().url(url).headers(headers).build()
                activeWorkers.incrementAndGet()
                try {
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            error("HTTP ${resp.code} fetching HLS segment")
                        }
                        val buffer = ByteArray(IO_BUFFER_BYTES)
                        partFile.outputStream().use { out ->
                            val input = resp.body.byteStream()
                            while (true) {
                                val read = input.read(buffer)
                                if (read <= 0) break
                                throttle.acquire(read)
                                out.write(buffer, 0, read)
                                writtenThisAttempt += read
                                totalDownloadedBytes.addAndGet(read.toLong())
                            }
                        }
                    }
                } finally {
                    activeWorkers.decrementAndGet()
                }

                if (partFile.length() <= 0L) {
                    error("Empty HLS segment returned for $url")
                }
                if (targetFile.exists()) targetFile.delete()
                if (!partFile.renameTo(targetFile)) {
                    partFile.copyTo(targetFile, overwrite = true)
                    partFile.delete()
                }
                return
            } catch (e: Throwable) {
                if (writtenThisAttempt > 0L) {
                    totalDownloadedBytes.addAndGet(-writtenThisAttempt)
                }
                partFile.delete()
                if (e is CancellationException) throw e
                lastError = e
                if (attempt + 1 < MAX_SEGMENT_RETRIES) {
                    delay(800L * (attempt + 1))
                }
            }
        }
        throw lastError ?: IllegalStateException("Failed to fetch HLS segment $url")
    }

    private fun resolveMediaPlaylist(url: String, headers: Headers): HlsMediaPlaylist {
        val text = fetchText(url, headers)
        return when (val parsed = HlsPlaylistParser.parse(url, text)) {
            is ParsedHlsPlaylist.Media -> parsed.playlist
            is ParsedHlsPlaylist.Master -> {
                val variantUrl = parsed.bestVariantUrl
                    ?: throw FallbackToFFmpegException("No playable media variant in HLS master playlist")
                val variantText = fetchText(variantUrl, headers)
                when (val sub = HlsPlaylistParser.parse(variantUrl, variantText)) {
                    is ParsedHlsPlaylist.Media -> sub.playlist
                    is ParsedHlsPlaylist.Master -> throw FallbackToFFmpegException("Nested HLS master playlist unsupported")
                }
            }
        }
    }

    private fun fetchText(url: String, headers: Headers): String {
        val req = Request.Builder().url(url).headers(headers).build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw FallbackToFFmpegException("HTTP ${resp.code} fetching HLS playlist")
            }
            resp.body.string()
        }
    }

    private fun downloadSmallFile(url: String, headers: Headers, dest: File) {
        val req = Request.Builder().url(url).headers(headers).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw FallbackToFFmpegException("HTTP ${resp.code} fetching HLS auxiliary file $url")
            }
            val bytes = resp.body.bytes()
            if (bytes.isEmpty()) {
                throw FallbackToFFmpegException("Empty HLS auxiliary file $url")
            }
            dest.writeBytes(bytes)
        }
    }

    companion object {
        const val HLS_SUBDIR_NAME = "hls"
        const val LOCAL_PLAYLIST_NAME = "local.m3u8"
        private const val MANIFEST_MARKER_FILE = "manifest_url.txt"
        private const val IO_BUFFER_BYTES = 32 * 1024
        private const val MAX_SEGMENT_RETRIES = 3
    }
}
