package eu.kanade.tachiyomi.data.download.anime.turbo

import eu.kanade.tachiyomi.data.download.anime.model.AnimeDownload
import eu.kanade.tachiyomi.data.download.engine.DownloadSection
import eu.kanade.tachiyomi.data.download.engine.DownloadTelemetryEmitter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import logcat.LogPriority
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import tachiyomi.core.common.util.system.logcat
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLongArray

class FallbackToFFmpegException(reason: String) : Exception(reason)

data class HttpRangeProbeResult(
    val contentLength: Long,
    val acceptRanges: Boolean,
    val etag: String?,
    val lastModified: String?,
)

/**
 * 1DM-style multi-connection HTTP Range downloader for progressive anime streams.
 *
 * Splits large files into `N` byte-range chunks written concurrently into a positional
 * [FileChannel], saves incremental checkpoints for pause/retry recovery, and falls back
 * transparently via [FallbackToFFmpegException] when servers refuse byte ranges or lack
 * a declared content length.
 */
class HttpRangeSegmentedDownloader(
    private val client: OkHttpClient,
    private val telemetryEmitter: DownloadTelemetryEmitter = DownloadTelemetryEmitter.NOOP,
) {

    suspend fun download(
        download: AnimeDownload,
        url: String,
        headers: Headers,
        stagingDir: File,
        connections: Int,
        speedLimitKiBPerSec: Int,
        resumable: Boolean,
    ): File = withContext(Dispatchers.IO) {
        val probe = probeRemoteFile(url, headers)
        if (probe.contentLength <= 0L) {
            throw FallbackToFFmpegException("Server did not report Content-Length for $url")
        }
        if (!probe.acceptRanges && connections > 1) {
            logcat(LogPriority.INFO) {
                "Server does not advertise Accept-Ranges for ${download.episode.name}; using 1 connection"
            }
        }

        stagingDir.mkdirs()
        val dataFile = File(stagingDir, DATA_FILE_NAME)
        val checkpointFile = File(stagingDir, CHECKPOINT_FILE_NAME)

        val checkpoint = loadOrCreateCheckpoint(
            checkpointFile = checkpointFile,
            dataFile = dataFile,
            url = url,
            probe = probe,
            requestedConnections = connections,
            resumable = resumable,
        )

        if (checkpoint.isComplete() && dataFile.exists() && dataFile.length() == checkpoint.totalLength) {
            download.estimatedTotalBytes = checkpoint.totalLength
            download.downloadedBytes = checkpoint.totalLength
            download.progress = 100
            download.partProgress = checkpoint.partFractions()
            download.activeConnections = 0
            download.turboModeLabel = "${checkpoint.segments.size} conn"
            return@withContext dataFile
        }

        // Pre-allocate destination file for lock-free disjoint positional writes
        if (!dataFile.exists() || dataFile.length() != checkpoint.totalLength) {
            RandomAccessFile(dataFile, "rw").use { raf ->
                raf.setLength(checkpoint.totalLength)
            }
        }

        val segmentBytes = AtomicLongArray(checkpoint.segments.size)
        checkpoint.segments.forEachIndexed { idx, seg ->
            segmentBytes.set(idx, seg.downloaded)
        }

        val activeWorkers = AtomicInteger(0)
        val throttle = BandwidthThrottle(speedLimitKiBPerSec)
        val totalLength = checkpoint.totalLength
        val effectiveConns = checkpoint.segments.size
        download.estimatedTotalBytes = totalLength
        download.turboModeLabel = "$effectiveConns conn"

        fun snapshotCheckpoint(): SegmentedCheckpoint {
            val updatedSegments = checkpoint.segments.mapIndexed { idx, seg ->
                seg.copy(downloaded = segmentBytes.get(idx).coerceIn(0L, seg.totalBytes))
            }
            return checkpoint.copy(segments = updatedSegments)
        }

        var lastSampleBytes = snapshotCheckpoint().totalDownloaded()
        var lastSampleTimeMs = System.currentTimeMillis()
        var currentSpeedBps = 0L

        fun publishProgress(persist: Boolean) {
            val snap = snapshotCheckpoint()
            val downloaded = snap.totalDownloaded()
            val now = System.currentTimeMillis()
            val elapsed = now - lastSampleTimeMs
            if (elapsed >= 250L) {
                val delta = (downloaded - lastSampleBytes).coerceAtLeast(0L)
                currentSpeedBps = (delta * 1000L) / elapsed
                lastSampleBytes = downloaded
                lastSampleTimeMs = now
            }

            download.downloadedBytes = downloaded
            download.estimatedTotalBytes = totalLength
            download.progress = ((downloaded * 100L) / totalLength).toInt().coerceIn(0, 99)
            download.currentSpeedBytesPerSecond = currentSpeedBps
            download.partProgress = snap.partFractions()
            download.activeConnections = activeWorkers.get().coerceAtLeast(0)

            if (downloaded > 0L) {
                telemetryEmitter.record(
                    section = DownloadSection.ANIME,
                    downloadKey = download.episode.id.toString(),
                    bytesDownloaded = downloaded,
                    bytesTotal = totalLength,
                    timestampMs = now,
                )
            }

            if (persist && resumable) {
                runCatching {
                    checkpointFile.writeText(SegmentedDownloadPlanner.encodeCheckpoint(snap))
                }
            }
        }

        try {
            publishProgress(persist = false)

            RandomAccessFile(dataFile, "rw").use { raf ->
                val channel = raf.channel
                coroutineScope {
                    val reporterJob = launch {
                        while (isActive) {
                            delay(PROGRESS_TICK_MS)
                            publishProgress(persist = true)
                        }
                    }

                    try {
                        val workerJobs = checkpoint.segments.map { segment ->
                            async(Dispatchers.IO) {
                                if (segment.isComplete) return@async
                                downloadSegmentWithRetry(
                                    url = url,
                                    headers = headers,
                                    segment = segment,
                                    segmentBytes = segmentBytes,
                                    channel = channel,
                                    throttle = throttle,
                                    activeWorkers = activeWorkers,
                                    useRangeHeader = checkpoint.acceptRanges || checkpoint.segments.size > 1,
                                )
                            }
                        }
                        workerJobs.awaitAll()
                    } finally {
                        reporterJob.cancel()
                    }
                }
                channel.force(true)
            }

            val finalCheckpoint = snapshotCheckpoint()
            if (!finalCheckpoint.isComplete()) {
                error("Segmented download finished incomplete (${finalCheckpoint.totalDownloaded()}/$totalLength)")
            }

            download.downloadedBytes = totalLength
            download.progress = 99
            download.partProgress = finalCheckpoint.partFractions()
            download.activeConnections = 0
            if (resumable) {
                runCatching {
                    checkpointFile.writeText(SegmentedDownloadPlanner.encodeCheckpoint(finalCheckpoint))
                }
            }
            dataFile
        } catch (e: Throwable) {
            withContext(NonCancellable) {
                activeWorkers.set(0)
                download.activeConnections = 0
                download.currentSpeedBytesPerSecond = 0L
                val snap = snapshotCheckpoint()
                download.downloadedBytes = snap.totalDownloaded()
                download.partProgress = snap.partFractions()
                if (resumable) {
                    runCatching {
                        checkpointFile.writeText(SegmentedDownloadPlanner.encodeCheckpoint(snap))
                    }
                }
            }
            if (e is CancellationException) throw e
            throw e
        }
    }

    private suspend fun downloadSegmentWithRetry(
        url: String,
        headers: Headers,
        segment: ByteRangeSegment,
        segmentBytes: AtomicLongArray,
        channel: FileChannel,
        throttle: BandwidthThrottle,
        activeWorkers: AtomicInteger,
        useRangeHeader: Boolean,
    ) {
        var lastError: Throwable? = null
        for (attempt in 0 until MAX_SEGMENT_RETRIES) {
            try {
                val downloadedSoFar = segmentBytes.get(segment.index).coerceIn(0L, segment.totalBytes)
                if (downloadedSoFar >= segment.totalBytes) return

                val reqStart = segment.start + downloadedSoFar
                val reqEnd = segment.endInclusive
                val reqBuilder = Request.Builder()
                    .url(url)
                    .headers(headers)
                if (useRangeHeader) {
                    reqBuilder.header("Range", "bytes=$reqStart-$reqEnd")
                }

                activeWorkers.incrementAndGet()
                try {
                    client.newCall(reqBuilder.build()).execute().use { response ->
                        if (useRangeHeader && response.code != 206) {
                            // Server refused Range mid-flight on attempt; fallback if single whole file isn't 200
                            if (segment.index == 0 && segment.start == 0L && response.code == 200) {
                                // Only acceptable if whole stream wasn't sharded beyond 1 segment
                                val declaredLen = response.header("Content-Length")?.toLongOrNull() ?: -1L
                                if (declaredLen > 0L && declaredLen != segment.totalBytes) {
                                    throw FallbackToFFmpegException("Range ignored (got HTTP 200 instead of 206)")
                                }
                            } else {
                                throw FallbackToFFmpegException("Expected HTTP 206 for byte range, got ${response.code}")
                            }
                        } else if (!useRangeHeader && !response.isSuccessful) {
                            throw IllegalStateException("HTTP ${response.code} downloading segment ${segment.index}")
                        }

                        val bodyStream = response.body.byteStream()
                        val buffer = ByteArray(IO_BUFFER_BYTES)
                        var filePos = reqStart
                        var segProgress = downloadedSoFar

                        while (segProgress < segment.totalBytes) {
                            val maxRead = minOf(buffer.size.toLong(), segment.totalBytes - segProgress).toInt()
                            val read = bodyStream.read(buffer, 0, maxRead)
                            if (read <= 0) break

                            throttle.acquire(read)

                            val byteBuffer = ByteBuffer.wrap(buffer, 0, read)
                            while (byteBuffer.hasRemaining()) {
                                val written = channel.write(byteBuffer, filePos)
                                filePos += written
                            }
                            segProgress += read
                            segmentBytes.set(segment.index, segProgress)
                        }

                        if (segProgress < segment.totalBytes) {
                            error("Truncated segment ${segment.index}: $segProgress/${segment.totalBytes}")
                        }
                    }
                } finally {
                    activeWorkers.decrementAndGet()
                }
                return
            } catch (e: Throwable) {
                if (e is CancellationException || e is FallbackToFFmpegException) throw e
                lastError = e
                if (attempt + 1 < MAX_SEGMENT_RETRIES) {
                    delay(1_000L * (attempt + 1))
                }
            }
        }
        throw lastError ?: IllegalStateException("Segment ${segment.index} failed")
    }

    private fun loadOrCreateCheckpoint(
        checkpointFile: File,
        dataFile: File,
        url: String,
        probe: HttpRangeProbeResult,
        requestedConnections: Int,
        resumable: Boolean,
    ): SegmentedCheckpoint {
        if (resumable && checkpointFile.exists() && dataFile.exists() && dataFile.length() == probe.contentLength) {
            val existing = runCatching { checkpointFile.readText() }.getOrNull()
                ?.let(SegmentedDownloadPlanner::decodeCheckpoint)
            if (existing != null &&
                existing.isCompatibleWith(
                    url = url,
                    totalLength = probe.contentLength,
                    etag = probe.etag,
                    lastModified = probe.lastModified,
                )
            ) {
                return existing
            }
        }

        if (!resumable) {
            checkpointFile.delete()
            dataFile.delete()
        }

        return SegmentedDownloadPlanner.buildInitialCheckpoint(
            url = url,
            totalLength = probe.contentLength,
            requestedConnections = requestedConnections,
            etag = probe.etag,
            lastModified = probe.lastModified,
            acceptRanges = probe.acceptRanges,
        )
    }

    private fun probeRemoteFile(url: String, headers: Headers): HttpRangeProbeResult {
        val headReq = Request.Builder()
            .url(url)
            .headers(headers)
            .head()
            .build()

        var contentLength = -1L
        var acceptRanges = false
        var etag: String? = null
        var lastModified: String? = null

        runCatching {
            client.newCall(headReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    acceptRanges = resp.header("Accept-Ranges")?.equals("bytes", ignoreCase = true) == true
                    etag = resp.header("ETag")
                    lastModified = resp.header("Last-Modified")
                }
            }
        }

        // If HEAD didn't confirm both content length and byte-range support, probe with bytes=0-0
        if (contentLength <= 0L || !acceptRanges) {
            val rangeReq = Request.Builder()
                .url(url)
                .headers(headers)
                .header("Range", "bytes=0-0")
                .build()
            runCatching {
                client.newCall(rangeReq).execute().use { resp ->
                    if (resp.code == 206) {
                        acceptRanges = true
                        val totalFromRange = resp.header("Content-Range")
                            ?.substringAfter('/')
                            ?.trim()
                            ?.takeIf { it != "*" }
                            ?.toLongOrNull()
                        if (totalFromRange != null && totalFromRange > 0L) {
                            contentLength = totalFromRange
                        }
                        etag = etag ?: resp.header("ETag")
                        lastModified = lastModified ?: resp.header("Last-Modified")
                    } else if (resp.isSuccessful && contentLength <= 0L) {
                        contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                        etag = etag ?: resp.header("ETag")
                        lastModified = lastModified ?: resp.header("Last-Modified")
                    }
                }
            }
        }

        return HttpRangeProbeResult(
            contentLength = contentLength,
            acceptRanges = acceptRanges,
            etag = etag,
            lastModified = lastModified,
        )
    }

    companion object {
        const val DATA_FILE_NAME = "payload.bin"
        const val CHECKPOINT_FILE_NAME = "segments.ckpt.json"
        private const val IO_BUFFER_BYTES = 64 * 1024
        private const val MAX_SEGMENT_RETRIES = 3
        private const val PROGRESS_TICK_MS = 400L
    }
}
