package eu.kanade.tachiyomi.ui.player

import java.util.Locale

internal object PlayerStreamRecovery {

    const val MAX_TRANSIENT_SAME_STREAM_RETRIES = 1

    fun resolveEpisodeSniffPageUrl(
        episodeUrl: String,
        sourceBaseUrl: String?,
    ): String? {
        val raw = episodeUrl.trim()
        if (raw.isEmpty()) return null
        val lower = raw.lowercase(Locale.ROOT)
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return raw
        }
        val base = sourceBaseUrl?.trim()?.trimEnd('/').orEmpty()
        if (base.isEmpty()) return null
        return if (raw.startsWith("/")) {
            "$base$raw"
        } else {
            "$base/$raw"
        }
    }

    fun resolveBestSniffTargetUrl(
        selectedVideoPageUrl: String?,
        episodeUrl: String,
        sourceBaseUrl: String?,
    ): String? {
        val page = selectedVideoPageUrl?.trim().orEmpty()
        val pageLower = page.lowercase(Locale.ROOT)
        if (pageLower.startsWith("http://") || pageLower.startsWith("https://")) {
            return page
        }
        return resolveEpisodeSniffPageUrl(
            episodeUrl = episodeUrl,
            sourceBaseUrl = sourceBaseUrl,
        )
    }

    fun mergeCookieHeader(
        headers: Map<String, String>,
        webViewCookie: String?,
    ): Map<String, String> {
        val cookie = webViewCookie?.trim().orEmpty()
        if (cookie.isEmpty()) return headers
        val result = LinkedHashMap(headers)
        val existingKey = result.keys.firstOrNull { it.equals("cookie", ignoreCase = true) }
        if (existingKey == null || result[existingKey].isNullOrBlank()) {
            result["Cookie"] = cookie
            return result
        }
        val existingPairs = result[existingKey].orEmpty()
            .split(';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .associateBy { it.substringBefore('=').trim() }
        val merged = LinkedHashMap(existingPairs)
        cookie.split(';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { pair ->
                val name = pair.substringBefore('=').trim()
                if (name.isNotEmpty() && !merged.containsKey(name)) {
                    merged[name] = pair
                }
            }
        result[existingKey] = merged.values.joinToString("; ")
        return result
    }

    fun isTransientSameStreamRetryEligible(
        retryCount: Int,
        videoUrl: String?,
    ): Boolean {
        if (retryCount >= MAX_TRANSIENT_SAME_STREAM_RETRIES) return false
        val lower = videoUrl?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return lower.startsWith("http://") || lower.startsWith("https://")
    }

    fun buildSniffedVideoTitle(url: String, index: Int): String {
        val cleanPath = url.substringBefore('?').lowercase(Locale.ROOT)
        val tag = when {
            cleanPath.endsWith(".m3u8") -> "HLS"
            cleanPath.endsWith(".mpd") -> "DASH"
            cleanPath.endsWith(".mp4") -> "MP4"
            cleanPath.endsWith(".webm") -> "WebM"
            else -> "Stream"
        }
        return "Sniffed $tag #${index + 1}"
    }

    fun formatStreamHudSummary(
        videoHeightPx: Int?,
        hwdecActive: String?,
        readAheadSeconds: Float,
        cacheSpeedBytesPerSec: Long? = null,
        videoCodec: String? = null,
        audioCodec: String? = null,
        audioChannels: Int? = null,
        droppedFrames: Int? = null,
    ): String? {
        val parts = mutableListOf<String>()
        val cleanVCodec = videoCodec?.trim()?.takeIf { it.isNotEmpty() }
        if (videoHeightPx != null && videoHeightPx > 0) {
            parts.add(if (cleanVCodec != null) "${videoHeightPx}p ($cleanVCodec)" else "${videoHeightPx}p")
        } else if (cleanVCodec != null) {
            parts.add(cleanVCodec)
        }
        val decoder = hwdecActive?.trim().orEmpty()
        if (decoder.isNotEmpty() && !decoder.equals("no", ignoreCase = true)) {
            parts.add("HW: $decoder")
        } else if ((videoHeightPx != null && videoHeightPx > 0) || cleanVCodec != null) {
            parts.add("SW")
        }
        val cleanACodec = audioCodec?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanACodec != null) {
            val ch = audioChannels?.takeIf { it > 0 }?.let { " ${it}ch" }.orEmpty()
            parts.add("Audio: $cleanACodec$ch")
        }
        if (droppedFrames != null && droppedFrames >= 0) {
            parts.add("Drop: $droppedFrames")
        }
        if (readAheadSeconds > 0f) {
            parts.add("Buffer: ${readAheadSeconds.toInt()}s")
        }
        if (cacheSpeedBytesPerSec != null && cacheSpeedBytesPerSec > 0L) {
            val kbps = cacheSpeedBytesPerSec / 1024L
            if (kbps >= 1024L) {
                parts.add(String.format(Locale.US, "%.1f MB/s", kbps / 1024f))
            } else if (kbps > 0L) {
                parts.add("$kbps KB/s")
            }
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" • ")
    }
}
