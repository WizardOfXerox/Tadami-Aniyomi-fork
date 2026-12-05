package eu.kanade.tachiyomi.ui.player

import eu.kanade.tachiyomi.takami.SniffSpec
import eu.kanade.tachiyomi.takami.video.sniff.MediaFilter
import eu.kanade.tachiyomi.takami.video.sniff.SniffHit
import eu.kanade.tachiyomi.takami.video.sniff.SniffRequest
import eu.kanade.tachiyomi.takami.video.sniff.SnifferState
import eu.kanade.tachiyomi.ui.discovery.SwipeLogic
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.discovery.model.DiscoveryMediaType
import tachiyomi.domain.discovery.model.DiscoveryRowType
import tachiyomi.domain.discovery.model.DiscoverySuggestion

class PlayerStreamRecoveryTest {

    @Test
    fun `resolveEpisodeSniffPageUrl joins relative paths and preserves full URLs`() {
        assertEquals(
            "https://example.org/watch/ep-1",
            PlayerStreamRecovery.resolveEpisodeSniffPageUrl("https://example.org/watch/ep-1", "https://ignored.test"),
        )
        assertEquals(
            "https://anime.example/ep/12",
            PlayerStreamRecovery.resolveEpisodeSniffPageUrl("/ep/12", "https://anime.example/"),
        )
        assertEquals(
            "https://anime.example/ep/12",
            PlayerStreamRecovery.resolveEpisodeSniffPageUrl("ep/12", "https://anime.example"),
        )
        assertNull(PlayerStreamRecovery.resolveEpisodeSniffPageUrl("/ep/12", null))
        assertNull(PlayerStreamRecovery.resolveEpisodeSniffPageUrl("   ", "https://anime.example"))
    }

    @Test
    fun `same stream retry is bounded and rejects local file URIs`() {
        assertTrue(PlayerStreamRecovery.isTransientSameStreamRetryEligible(0, "https://cdn.example/video.m3u8"))
        assertFalse(PlayerStreamRecovery.isTransientSameStreamRetryEligible(1, "https://cdn.example/video.m3u8"))
        assertFalse(PlayerStreamRecovery.isTransientSameStreamRetryEligible(0, "content://downloads/ep1.mp4"))
        assertFalse(PlayerStreamRecovery.isTransientSameStreamRetryEligible(0, ""))
    }

    @Test
    fun `formatStreamHudSummary omits missing metrics and formats known values`() {
        assertNull(PlayerStreamRecovery.formatStreamHudSummary(null, "no", 0f, null))
        assertEquals(
            "1080p • HW: mediacodec-copy • Buffer: 14s • 1.5 MB/s",
            PlayerStreamRecovery.formatStreamHudSummary(
                videoHeightPx = 1080,
                hwdecActive = "mediacodec-copy",
                readAheadSeconds = 14.4f,
                cacheSpeedBytesPerSec = 1_536L * 1024L,
            ),
        )
        assertEquals(
            "720p (h264) • HW: mediacodec-copy • Audio: aac 2ch • Drop: 0 • Buffer: 10s",
            PlayerStreamRecovery.formatStreamHudSummary(
                videoHeightPx = 720,
                hwdecActive = "mediacodec-copy",
                readAheadSeconds = 10f,
                cacheSpeedBytesPerSec = null,
                videoCodec = "h264",
                audioCodec = "aac",
                audioChannels = 2,
                droppedFrames = 0,
            ),
        )
        assertEquals(
            "720p • SW",
            PlayerStreamRecovery.formatStreamHudSummary(
                videoHeightPx = 720,
                hwdecActive = "no",
                readAheadSeconds = 0f,
                cacheSpeedBytesPerSec = null,
            ),
        )
    }

    @Test
    fun `resolveBestSniffTargetUrl prefers HTTP pageUrl and falls back to episodeUrl`() {
        assertEquals(
            "https://embed.example/player/42",
            PlayerStreamRecovery.resolveBestSniffTargetUrl(
                selectedVideoPageUrl = "https://embed.example/player/42",
                episodeUrl = "/watch/42",
                sourceBaseUrl = "https://anime.example",
            ),
        )
        assertEquals(
            "https://anime.example/watch/42",
            PlayerStreamRecovery.resolveBestSniffTargetUrl(
                selectedVideoPageUrl = " ",
                episodeUrl = "/watch/42",
                sourceBaseUrl = "https://anime.example",
            ),
        )
    }

    @Test
    fun `mergeCookieHeader preserves existing keys and appends missing WebView cookies`() {
        assertEquals(
            mapOf("Referer" to "https://a", "Cookie" to "cf=123; sid=abc"),
            PlayerStreamRecovery.mergeCookieHeader(
                headers = mapOf("Referer" to "https://a"),
                webViewCookie = "cf=123; sid=abc",
            ),
        )
        assertEquals(
            mapOf("Cookie" to "sid=keep; extra=new"),
            PlayerStreamRecovery.mergeCookieHeader(
                headers = mapOf("Cookie" to "sid=keep"),
                webViewCookie = "sid=override; extra=new",
            ),
        )
    }

    @Test
    fun `MediaFilter ranks HLS masters and drops segments and ad trackers`() {
        val hits = listOf(
            SniffHit("https://doubleclick.net/ads/video.mp4", "video/mp4"),
            SniffHit("https://cdn.example/seg-001.ts", "video/mp2t"),
            SniffHit("https://cdn.example/playlist.m3u8", "application/vnd.apple.mpegurl"),
            SniffHit("https://cdn.example/master.m3u8", "application/vnd.apple.mpegurl"),
            SniffHit("https://cdn.example/video.mp4", "video/mp4"),
        )
        val kept = MediaFilter.keep(
            hits = hits,
            spec = SniffSpec(),
            master = setOf("https://cdn.example/master.m3u8"),
        )
        assertEquals(
            listOf(
                "https://cdn.example/master.m3u8",
                "https://cdn.example/video.mp4",
                "https://cdn.example/playlist.m3u8",
            ),
            kept.map { it.url },
        )
    }

    @Test
    fun `SnifferState tracks settle window and max page guard`() {
        val state = SnifferState(SniffRequest(url = "https://a", timeoutMs = 5_000, settleMs = 1_000, maxPages = 1))
        assertTrue(state.beginPage())
        assertFalse(state.beginPage())
        assertTrue(state.hit(1_000L))
        assertFalse(state.hit(1_200L))
        assertFalse(state.settled(1_900L))
        assertTrue(state.settled(2_000L))
    }

    @Test
    fun `SwipeLogic respects stack depth limit`() {
        val items = (1..35).map { idx ->
            DiscoverySuggestion(
                id = idx.toLong(),
                mediaType = DiscoveryMediaType.ANIME,
                rowType = DiscoveryRowType.TREND,
                title = "Title $idx",
                cleanTitle = "Title $idx",
                coverUrl = "",
                reason = null,
                seedTitle = null,
                provider = "test",
                score = idx.toDouble(),
                position = idx.toLong(),
                createdAt = 1L,
                sourceId = 1L,
            )
        }
        val stack = SwipeLogic.stack(items)
        assertEquals(SwipeLogic.MAX_CARDS, stack.cards.size)
        assertEquals("Title 1", stack.current?.cleanTitle)
        assertEquals("Title 2", stack.advance().current?.cleanTitle)
    }
}
