package eu.kanade.tachiyomi.data.download.anime.turbo

import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicLong

/**
 * Pure 1DM-style multi-connection segment planning, resume checkpoint serialization,
 * ETA math, and shared token-bucket bandwidth throttling.
 *
 * Kept free of Android framework dependencies so every piece can be verified directly
 * on the JVM unit-test runner.
 */
@Serializable
data class ByteRangeSegment(
    val index: Int,
    val start: Long,
    val endInclusive: Long,
    val downloaded: Long = 0L,
) {
    val totalBytes: Long
        get() = (endInclusive - start + 1L).coerceAtLeast(0L)

    val isComplete: Boolean
        get() = totalBytes > 0L && downloaded >= totalBytes

    val remainingStart: Long
        get() = (start + downloaded).coerceAtMost(endInclusive + 1L)

    val remainingBytes: Long
        get() = (totalBytes - downloaded).coerceAtLeast(0L)

    val fraction: Float
        get() = if (totalBytes <= 0L) 0f else (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
}

@Serializable
data class SegmentedCheckpoint(
    val url: String,
    val totalLength: Long,
    val etag: String? = null,
    val lastModified: String? = null,
    val acceptRanges: Boolean = true,
    val segments: List<ByteRangeSegment>,
) {
    fun totalDownloaded(): Long = segments.sumOf { it.downloaded.coerceIn(0L, it.totalBytes) }

    fun remainingBytes(): Long = (totalLength - totalDownloaded()).coerceAtLeast(0L)

    fun isComplete(): Boolean = totalLength > 0L && segments.isNotEmpty() && segments.all { it.isComplete }

    fun partFractions(): List<Float> = segments.map { it.fraction }

    fun progressPercent(): Int {
        if (totalLength <= 0L) return 0
        return ((totalDownloaded() * 100L) / totalLength).toInt().coerceIn(0, 100)
    }

    fun isCompatibleWith(
        url: String,
        totalLength: Long,
        etag: String?,
        lastModified: String?,
    ): Boolean {
        if (this.url != url || this.totalLength != totalLength || totalLength <= 0L) return false
        if (segments.isEmpty()) return false
        if (this.etag != null && etag != null && this.etag != etag) return false
        if (this.etag == null && etag == null && this.lastModified != null && lastModified != null && this.lastModified != lastModified) {
            return false
        }
        var expectedStart = 0L
        for (segment in segments) {
            if (segment.start != expectedStart || segment.endInclusive < segment.start) return false
            if (segment.downloaded < 0L || segment.downloaded > segment.totalBytes) return false
            expectedStart = segment.endInclusive + 1L
        }
        return expectedStart == totalLength
    }
}

object SegmentedDownloadPlanner {
    const val MIN_CHUNK_SIZE_BYTES = 512L * 1024L
    const val MAX_CONNECTIONS = 16

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun computeSegments(
        totalLength: Long,
        requestedConnections: Int,
        minChunkSizeBytes: Long = MIN_CHUNK_SIZE_BYTES,
    ): List<ByteRangeSegment> {
        if (totalLength <= 0L) return emptyList()
        val safeMinChunk = minChunkSizeBytes.coerceAtLeast(1L)
        val maxSegmentsBySize = maxOf(1L, totalLength / safeMinChunk).toInt()
        val count = requestedConnections.coerceIn(1, minOf(MAX_CONNECTIONS, maxSegmentsBySize))

        val baseSize = totalLength / count
        val remainder = totalLength % count
        val segments = ArrayList<ByteRangeSegment>(count)
        var cursor = 0L
        for (index in 0 until count) {
            val size = baseSize + if (index < remainder) 1L else 0L
            val end = cursor + size - 1L
            segments.add(ByteRangeSegment(index = index, start = cursor, endInclusive = end, downloaded = 0L))
            cursor = end + 1L
        }
        return segments
    }

    fun buildInitialCheckpoint(
        url: String,
        totalLength: Long,
        requestedConnections: Int,
        etag: String? = null,
        lastModified: String? = null,
        acceptRanges: Boolean = true,
        minChunkSizeBytes: Long = MIN_CHUNK_SIZE_BYTES,
    ): SegmentedCheckpoint {
        val effectiveConnections = if (acceptRanges) requestedConnections else 1
        return SegmentedCheckpoint(
            url = url,
            totalLength = totalLength,
            etag = etag?.takeIf { it.isNotBlank() },
            lastModified = lastModified?.takeIf { it.isNotBlank() },
            acceptRanges = acceptRanges,
            segments = computeSegments(totalLength, effectiveConnections, minChunkSizeBytes),
        )
    }

    fun encodeCheckpoint(checkpoint: SegmentedCheckpoint): String = json.encodeToString(checkpoint)

    fun decodeCheckpoint(raw: String): SegmentedCheckpoint? {
        return runCatching { json.decodeFromString<SegmentedCheckpoint>(raw) }.getOrNull()
    }

    fun computeEtaSeconds(
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSec: Long,
    ): Long? {
        if (speedBytesPerSec <= 0L || totalBytes <= downloadedBytes) return null
        return (totalBytes - downloadedBytes) / speedBytesPerSec
    }

    fun shouldUseSegmentedHttp(
        url: String,
        hasExternalAudio: Boolean,
        hasExternalSubtitles: Boolean,
        hasFfmpegStreamArgs: Boolean,
    ): Boolean {
        val lower = url.lowercase()
        val isHttp = lower.startsWith("http://") || lower.startsWith("https://")
        if (!isHttp) return false
        if (isHlsUrl(lower)) return false
        if (lower.contains(".mpd")) return false
        if (hasFfmpegStreamArgs) return false
        // Progressive files with external subtitles/audio can still be downloaded in parallel as
        // a raw file and fast-muxed locally with ffmpeg -c copy, or directly copied if none.
        val isLoopback = lower.contains("127.0.0.1") || lower.contains("localhost")
        return !isLoopback || (!hasExternalAudio && !hasExternalSubtitles)
    }

    fun isHlsUrl(url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return path.endsWith(".m3u8") || path.contains(".m3u8/") || url.contains(".m3u8", ignoreCase = true)
    }
}

/**
 * Shared token-bucket throttle across concurrent segment workers.
 */
class BandwidthThrottle(
    limitKiBPerSec: Int,
    private val nanoTimeProvider: () -> Long = { System.nanoTime() },
) {
    private val bytesPerSec: Long = if (limitKiBPerSec > 0) limitKiBPerSec.toLong() * 1024L else 0L
    private val nextPermitNanos = AtomicLong(nanoTimeProvider())

    val isEnabled: Boolean
        get() = bytesPerSec > 0L

    suspend fun acquire(bytes: Int) {
        if (bytesPerSec <= 0L || bytes <= 0) return
        val intervalNanos = (bytes.toLong() * 1_000_000_000L) / bytesPerSec
        while (true) {
            val now = nanoTimeProvider()
            val prev = nextPermitNanos.get()
            val scheduled = maxOf(now, prev)
            val updated = scheduled + intervalNanos
            if (nextPermitNanos.compareAndSet(prev, updated)) {
                val waitNanos = scheduled - now
                if (waitNanos > 1_000_000L) {
                    val waitMs = (waitNanos / 1_000_000L).coerceAtMost(1_000L)
                    delay(waitMs)
                }
                return
            }
        }
    }
}
