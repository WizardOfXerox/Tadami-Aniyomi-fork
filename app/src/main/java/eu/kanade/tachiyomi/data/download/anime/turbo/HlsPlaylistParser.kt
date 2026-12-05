package eu.kanade.tachiyomi.data.download.anime.turbo

import java.net.URI

data class HlsKey(
    val method: String,
    val uri: String? = null,
    val iv: String? = null,
)

data class HlsSegment(
    val index: Int,
    val url: String,
    val durationSeconds: Double,
    val title: String = "",
    val key: HlsKey? = null,
    val mapUri: String? = null,
    val discontinuity: Boolean = false,
)

data class HlsMediaPlaylist(
    val targetDuration: Int,
    val mediaSequence: Long,
    val isEndList: Boolean,
    val playlistType: String? = null,
    val segments: List<HlsSegment>,
    val unsupportedReason: String? = null,
)

sealed class ParsedHlsPlaylist {
    data class Master(
        val bestVariantUrl: String?,
        val variantsCount: Int,
    ) : ParsedHlsPlaylist()

    data class Media(
        val playlist: HlsMediaPlaylist,
    ) : ParsedHlsPlaylist()
}

/**
 * Pure M3U8 parser and local `file://` playlist rewriter for multi-threaded VOD HLS downloads.
 */
object HlsPlaylistParser {

    fun parse(baseUrl: String, content: String): ParsedHlsPlaylist {
        val lines = content.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()

        if (lines.any { it.startsWith("#EXT-X-STREAM-INF") }) {
            var bestBandwidth = -1L
            var bestUrl: String? = null
            var variantsCount = 0
            var i = 0
            while (i < lines.size) {
                val line = lines[i]
                if (line.startsWith("#EXT-X-STREAM-INF")) {
                    val bw = Regex("BANDWIDTH=(\\d+)").find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                    var nextIndex = i + 1
                    while (nextIndex < lines.size && lines[nextIndex].startsWith("#")) {
                        nextIndex++
                    }
                    if (nextIndex < lines.size) {
                        variantsCount++
                        val resolved = resolveUrl(baseUrl, lines[nextIndex])
                        if (bw >= bestBandwidth) {
                            bestBandwidth = bw
                            bestUrl = resolved
                        }
                    }
                    i = nextIndex + 1
                } else {
                    i++
                }
            }
            return ParsedHlsPlaylist.Master(bestVariantUrl = bestUrl, variantsCount = variantsCount)
        }

        var targetDuration = 10
        var mediaSequence = 0L
        var isEndList = false
        var playlistType: String? = null
        var currentKey: HlsKey? = null
        var currentMapUri: String? = null
        var pendingDuration = 0.0
        var pendingTitle = ""
        var pendingDiscontinuity = false
        var unsupportedReason: String? = null
        val segments = mutableListOf<HlsSegment>()

        var index = 0
        for (line in lines) {
            when {
                line.startsWith("#EXT-X-TARGETDURATION:") -> {
                    targetDuration = line.substringAfter(':').trim().toIntOrNull() ?: 10
                }
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    mediaSequence = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                }
                line.startsWith("#EXT-X-PLAYLIST-TYPE:") -> {
                    playlistType = line.substringAfter(':').trim()
                }
                line == "#EXT-X-ENDLIST" -> {
                    isEndList = true
                }
                line == "#EXT-X-DISCONTINUITY" -> {
                    pendingDiscontinuity = true
                }
                line.startsWith("#EXT-X-BYTERANGE:") -> {
                    unsupportedReason = unsupportedReason ?: "HLS byte-range playlist"
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    val rawUri = extractQuotedAttr(line, "URI")
                    if (rawUri != null) {
                        currentMapUri = resolveUrl(baseUrl, rawUri)
                    }
                    if (line.contains("BYTERANGE", ignoreCase = true)) {
                        unsupportedReason = unsupportedReason ?: "HLS map byte-range"
                    }
                }
                line.startsWith("#EXT-X-KEY:") -> {
                    val method = extractAttr(line, "METHOD")?.uppercase() ?: "NONE"
                    if (method == "NONE") {
                        currentKey = null
                    } else if (method == "AES-128") {
                        val rawUri = extractQuotedAttr(line, "URI")
                        val iv = extractAttr(line, "IV")
                        currentKey = if (rawUri != null) {
                            HlsKey(method = method, uri = resolveUrl(baseUrl, rawUri), iv = iv)
                        } else {
                            unsupportedReason = unsupportedReason ?: "Missing AES-128 key URI"
                            null
                        }
                    } else {
                        unsupportedReason = unsupportedReason ?: "Unsupported HLS encryption: $method"
                    }
                }
                line.startsWith("#EXTINF:") -> {
                    val body = line.substringAfter(':')
                    val commaIdx = body.indexOf(',')
                    val durStr = if (commaIdx >= 0) body.substring(0, commaIdx) else body
                    pendingDuration = durStr.trim().toDoubleOrNull() ?: 0.0
                    pendingTitle = if (commaIdx >= 0) body.substring(commaIdx + 1) else ""
                }
                !line.startsWith("#") -> {
                    segments.add(
                        HlsSegment(
                            index = index++,
                            url = resolveUrl(baseUrl, line),
                            durationSeconds = pendingDuration,
                            title = pendingTitle,
                            key = currentKey,
                            mapUri = currentMapUri,
                            discontinuity = pendingDiscontinuity,
                        ),
                    )
                    pendingDuration = 0.0
                    pendingTitle = ""
                    pendingDiscontinuity = false
                }
            }
        }

        if (!isEndList) {
            unsupportedReason = unsupportedReason ?: "Live / incomplete HLS playlist (missing #EXT-X-ENDLIST)"
        }
        if (segments.isEmpty()) {
            unsupportedReason = unsupportedReason ?: "Empty HLS playlist"
        }

        return ParsedHlsPlaylist.Media(
            HlsMediaPlaylist(
                targetDuration = targetDuration,
                mediaSequence = mediaSequence,
                isEndList = isEndList,
                playlistType = playlistType,
                segments = segments,
                unsupportedReason = unsupportedReason,
            ),
        )
    }

    fun buildLocalMediaPlaylist(
        playlist: HlsMediaPlaylist,
        segmentFileNames: List<String>,
        initFileMap: Map<String, String> = emptyMap(),
        keyFileMap: Map<String, String> = emptyMap(),
    ): String {
        require(segmentFileNames.size == playlist.segments.size) {
            "Segment filename count (${segmentFileNames.size}) must match playlist segments (${playlist.segments.size})"
        }
        val sb = StringBuilder()
        sb.appendLine("#EXTM3U")
        sb.appendLine("#EXT-X-VERSION:3")
        sb.appendLine("#EXT-X-TARGETDURATION:${playlist.targetDuration.coerceAtLeast(1)}")
        sb.appendLine("#EXT-X-MEDIA-SEQUENCE:${playlist.mediaSequence}")
        if (!playlist.playlistType.isNullOrBlank()) {
            sb.appendLine("#EXT-X-PLAYLIST-TYPE:${playlist.playlistType}")
        }

        var activeKey: HlsKey? = null
        var activeMap: String? = null

        playlist.segments.forEachIndexed { idx, segment ->
            if (segment.discontinuity) {
                sb.appendLine("#EXT-X-DISCONTINUITY")
            }
            if (segment.key != activeKey) {
                activeKey = segment.key
                val key = activeKey
                if (key == null) {
                    sb.appendLine("#EXT-X-KEY:METHOD=NONE")
                } else {
                    val localKey = keyFileMap[key.uri] ?: key.uri.orEmpty()
                    val ivPart = key.iv?.let { ",IV=$it" }.orEmpty()
                    sb.appendLine("#EXT-X-KEY:METHOD=${key.method},URI=\"$localKey\"$ivPart")
                }
            }
            if (segment.mapUri != activeMap) {
                activeMap = segment.mapUri
                val map = activeMap
                if (map != null) {
                    val localMap = initFileMap[map] ?: map
                    sb.appendLine("#EXT-X-MAP:URI=\"$localMap\"")
                }
            }
            sb.appendLine("#EXTINF:${segment.durationSeconds},${segment.title}")
            sb.appendLine(segmentFileNames[idx])
        }
        sb.appendLine("#EXT-X-ENDLIST")
        return sb.toString()
    }

    fun resolveUrl(baseUrl: String, relativeOrAbsolute: String): String {
        return runCatching {
            URI(baseUrl).resolve(relativeOrAbsolute).toString()
        }.getOrDefault(relativeOrAbsolute)
    }

    private fun extractQuotedAttr(line: String, name: String): String? {
        return Regex("$name=\"([^\"]+)\"").find(line)?.groupValues?.getOrNull(1)
    }

    private fun extractAttr(line: String, name: String): String? {
        return Regex("$name=([^,\\s]+)").find(line)?.groupValues?.getOrNull(1)?.trim('"')
    }
}
