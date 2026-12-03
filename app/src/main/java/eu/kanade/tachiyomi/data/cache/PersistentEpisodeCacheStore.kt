package eu.kanade.tachiyomi.data.cache

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class CachedByteRange(
    val start: Long,
    val endInclusive: Long,
)

@Serializable
data class CachedEpisodeMeta(
    val key: String,
    val animeId: Long? = null,
    val episodeId: Long? = null,
    val videoTitle: String = "",
    val sourceUrl: String = "",
    val contentLength: Long = -1L,
    val contentType: String = "video/mp4",
    val acceptRanges: Boolean = false,
    val createdAt: Long = 0L,
    val lastAccessAt: Long = 0L,
    val ranges: List<CachedByteRange> = emptyList(),
)

data class PersistentEpisodeCacheStats(
    val episodeCount: Int,
    val totalBytes: Long,
)

internal fun isProgressiveCacheableVideoUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val lower = url.trim().lowercase()
    if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
    if (lower.startsWith("http://127.0.0.1") || lower.startsWith("http://localhost")) return false
    if (lower.contains(".m3u8") || lower.contains(".mpd")) return false
    return true
}

internal fun computePersistentEpisodeCacheKey(
    animeId: Long?,
    episodeId: Long?,
    videoTitle: String,
    videoUrl: String,
): String {
    val normalizedQuality = videoTitle.trim().ifBlank { videoUrl.substringBefore('?').trim() }
    val raw = if (animeId != null && episodeId != null) {
        "ep:$animeId:$episodeId:$normalizedQuality"
    } else {
        "url:$videoUrl"
    }
    val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }.take(32)
}

internal fun mergeByteRanges(ranges: List<CachedByteRange>): List<CachedByteRange> {
    val valid = ranges
        .filter { it.start >= 0L && it.endInclusive >= it.start }
        .sortedBy { it.start }
    if (valid.isEmpty()) return emptyList()
    val merged = mutableListOf(valid.first())
    for (i in 1 until valid.size) {
        val current = valid[i]
        val last = merged.last()
        if (current.start <= last.endInclusive + 1L) {
            merged[merged.lastIndex] = CachedByteRange(
                start = last.start,
                endInclusive = maxOf(last.endInclusive, current.endInclusive),
            )
        } else {
            merged.add(current)
        }
    }
    return merged
}

internal fun computeMissingRanges(
    contentLength: Long,
    cachedRanges: List<CachedByteRange>,
): List<CachedByteRange> {
    if (contentLength <= 0L) return emptyList()
    val maxByte = contentLength - 1L
    val merged = mergeByteRanges(cachedRanges)
    if (merged.isEmpty()) return listOf(CachedByteRange(0L, maxByte))
    val missing = mutableListOf<CachedByteRange>()
    var cursor = 0L
    for (range in merged) {
        if (range.start > maxByte) break
        if (range.start > cursor) {
            missing.add(CachedByteRange(cursor, minOf(range.start - 1L, maxByte)))
        }
        cursor = maxOf(cursor, minOf(range.endInclusive + 1L, contentLength))
        if (cursor > maxByte) break
    }
    if (cursor <= maxByte) {
        missing.add(CachedByteRange(cursor, maxByte))
    }
    return missing
}

internal fun totalCachedBytes(ranges: List<CachedByteRange>): Long {
    return mergeByteRanges(ranges).sumOf { it.endInclusive - it.start + 1L }
}

internal fun isEpisodeFullyCached(
    contentLength: Long,
    cachedRanges: List<CachedByteRange>,
): Boolean {
    if (contentLength <= 0L) return false
    return computeMissingRanges(contentLength, cachedRanges).isEmpty()
}

class PersistentEpisodeCacheStore(
    private val cacheRoot: File,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    private val keyLocks = ConcurrentHashMap<String, Any>()

    init {
        if (!cacheRoot.exists()) {
            cacheRoot.mkdirs()
        }
    }

    private fun lockFor(key: String): Any = keyLocks.computeIfAbsent(key) { Any() }

    private fun dataFile(key: String): File = File(cacheRoot, "$key.dat")

    private fun metaFile(key: String): File = File(cacheRoot, "$key.meta")

    fun getMeta(key: String): CachedEpisodeMeta? {
        synchronized(lockFor(key)) {
            val file = metaFile(key)
            if (!file.exists()) return null
            return runCatching {
                json.decodeFromString(CachedEpisodeMeta.serializer(), file.readText())
            }.getOrNull()
        }
    }

    fun getOrCreateMeta(
        key: String,
        animeId: Long?,
        episodeId: Long?,
        videoTitle: String,
        sourceUrl: String,
        nowMs: Long = System.currentTimeMillis(),
    ): CachedEpisodeMeta {
        synchronized(lockFor(key)) {
            val existing = getMetaLocked(key)
            val updated = if (existing != null) {
                existing.copy(
                    sourceUrl = sourceUrl,
                    lastAccessAt = nowMs,
                )
            } else {
                CachedEpisodeMeta(
                    key = key,
                    animeId = animeId,
                    episodeId = episodeId,
                    videoTitle = videoTitle,
                    sourceUrl = sourceUrl,
                    createdAt = nowMs,
                    lastAccessAt = nowMs,
                )
            }
            saveMetaLocked(updated)
            return updated
        }
    }

    fun updateStreamInfo(
        key: String,
        contentLength: Long,
        contentType: String,
        acceptRanges: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): CachedEpisodeMeta? {
        synchronized(lockFor(key)) {
            val existing = getMetaLocked(key) ?: return null
            val resolvedLength = if (contentLength > 0L) contentLength else existing.contentLength
            val updated = existing.copy(
                contentLength = resolvedLength,
                contentType = contentType.ifBlank { existing.contentType },
                acceptRanges = acceptRanges || existing.acceptRanges,
                lastAccessAt = nowMs,
            )
            saveMetaLocked(updated)
            return updated
        }
    }

    fun writeRange(
        key: String,
        offset: Long,
        buffer: ByteArray,
        length: Int,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (offset < 0L || length <= 0) return
        synchronized(lockFor(key)) {
            val meta = getMetaLocked(key) ?: return
            if (!cacheRoot.exists()) cacheRoot.mkdirs()
            val file = dataFile(key)
            RandomAccessFile(file, "rw").use { raf ->
                raf.seek(offset)
                raf.write(buffer, 0, length)
            }
            val newRanges = mergeByteRanges(
                meta.ranges + CachedByteRange(offset, offset + length - 1L),
            )
            saveMetaLocked(meta.copy(ranges = newRanges, lastAccessAt = nowMs))
        }
    }

    fun readCachedSlice(
        key: String,
        offset: Long,
        destination: ByteArray,
    ): Int {
        if (offset < 0L || destination.isEmpty()) return 0
        synchronized(lockFor(key)) {
            val meta = getMetaLocked(key) ?: return 0
            val dat = dataFile(key)
            if (!dat.exists()) return 0
            val interval = meta.ranges.firstOrNull { offset in it.start..it.endInclusive } ?: return 0
            val available = (interval.endInclusive - offset + 1L).coerceAtMost(destination.size.toLong()).toInt()
            if (available <= 0) return 0
            val bytesRead = RandomAccessFile(dat, "r").use { raf ->
                if (offset >= raf.length()) return 0
                raf.seek(offset)
                raf.read(destination, 0, available)
            }.coerceAtLeast(0)
            return bytesRead
        }
    }

    fun findNextCachedStartAfter(key: String, offset: Long): Long? {
        synchronized(lockFor(key)) {
            val meta = getMetaLocked(key) ?: return null
            return meta.ranges.firstOrNull { it.start > offset }?.start
        }
    }

    fun copyCachedFileTo(key: String, outputStream: OutputStream, onCopied: (Long) -> Unit = {}) {
        synchronized(lockFor(key)) {
            val dat = dataFile(key)
            require(dat.exists()) { "Cached file missing for $key" }
            val buf = ByteArray(DEFAULT_COPY_BUFFER_SIZE)
            var totalCopied = 0L
            dat.inputStream().use { input: InputStream ->
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    outputStream.write(buf, 0, read)
                    totalCopied += read
                    onCopied(totalCopied)
                }
            }
            outputStream.flush()
        }
    }

    fun deleteEntry(key: String) {
        synchronized(lockFor(key)) {
            dataFile(key).delete()
            metaFile(key).delete()
        }
    }

    fun evictExpiredAndExcess(
        retentionHours: Int,
        maxEpisodes: Int,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val entries = listAllMetas()
        val surviving = mutableListOf<CachedEpisodeMeta>()
        val ttlMs = if (retentionHours > 0) retentionHours.toLong() * 3_600_000L else Long.MAX_VALUE

        for (entry in entries) {
            val datExists = dataFile(entry.key).exists()
            val expired = retentionHours > 0 && (nowMs - entry.lastAccessAt) > ttlMs
            if (!datExists || expired) {
                deleteEntry(entry.key)
            } else {
                surviving.add(entry)
            }
        }

        val limit = maxEpisodes.coerceAtLeast(1)
        if (surviving.size > limit) {
            val sortedOldestFirst = surviving.sortedBy { it.lastAccessAt }
            val toDelete = sortedOldestFirst.take(surviving.size - limit)
            for (victim in toDelete) {
                deleteEntry(victim.key)
            }
        }
    }

    fun stats(): PersistentEpisodeCacheStats {
        if (!cacheRoot.exists()) return PersistentEpisodeCacheStats(0, 0L)
        val metas = listAllMetas()
        val total = metas.sumOf { meta ->
            val dat = dataFile(meta.key)
            if (dat.exists()) totalCachedBytes(meta.ranges).coerceAtLeast(0L) else 0L
        }
        return PersistentEpisodeCacheStats(
            episodeCount = metas.count { dataFile(it.key).exists() },
            totalBytes = total,
        )
    }

    fun clearAll() {
        if (!cacheRoot.exists()) return
        cacheRoot.listFiles()?.forEach { it.delete() }
    }

    private fun listAllMetas(): List<CachedEpisodeMeta> {
        if (!cacheRoot.exists()) return emptyList()
        return cacheRoot.listFiles { file -> file.extension == "meta" }
            .orEmpty()
            .mapNotNull { file ->
                runCatching {
                    json.decodeFromString(CachedEpisodeMeta.serializer(), file.readText())
                }.getOrNull()
            }
    }

    private fun getMetaLocked(key: String): CachedEpisodeMeta? {
        val file = metaFile(key)
        if (!file.exists()) return null
        return runCatching {
            json.decodeFromString(CachedEpisodeMeta.serializer(), file.readText())
        }.getOrNull()
    }

    private fun saveMetaLocked(meta: CachedEpisodeMeta) {
        if (!cacheRoot.exists()) cacheRoot.mkdirs()
        val tmp = File(cacheRoot, "${meta.key}.meta.tmp")
        tmp.writeText(json.encodeToString(CachedEpisodeMeta.serializer(), meta))
        val target = metaFile(meta.key)
        if (!tmp.renameTo(target)) {
            target.writeText(tmp.readText())
            tmp.delete()
        }
    }

    companion object {
        private const val DEFAULT_COPY_BUFFER_SIZE = 64 * 1024

        fun defaultDirectory(context: Context): File = File(context.cacheDir, "episode_cache")
    }
}
