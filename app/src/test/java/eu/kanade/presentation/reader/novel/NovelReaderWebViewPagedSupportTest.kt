package eu.kanade.presentation.reader.novel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NovelReaderWebViewPagedSupportTest {
    @Test
    fun `paged mode is active only when webview and page reader enabled outside book mode`() {
        assertTrue(isWebViewPagedModeActive(showWebView = true, pageReaderEnabled = true, isBookMode = false))
        assertFalse(isWebViewPagedModeActive(showWebView = true, pageReaderEnabled = false, isBookMode = false))
        assertFalse(isWebViewPagedModeActive(showWebView = false, pageReaderEnabled = true, isBookMode = false))
        assertFalse(isWebViewPagedModeActive(showWebView = true, pageReaderEnabled = true, isBookMode = true))
    }

    @Test
    fun `total pages ignores subpixel column slop`() {
        assertEquals(1, resolveWebViewPagedTotalPages(scrollWidthPx = 1080, viewportWidthPx = 1080))
        assertEquals(1, resolveWebViewPagedTotalPages(scrollWidthPx = 1084, viewportWidthPx = 1080))
        assertEquals(2, resolveWebViewPagedTotalPages(scrollWidthPx = 1085, viewportWidthPx = 1080))
        assertEquals(3, resolveWebViewPagedTotalPages(scrollWidthPx = 3240, viewportWidthPx = 1080))
    }

    @Test
    fun `page index and target scrollX round trip cleanly`() {
        val viewport = 1080
        val total = 5
        val targetX = resolveWebViewPagedTargetScrollX(pageIndex = 3, viewportWidthPx = viewport, totalPages = total)
        assertEquals(3240, targetX)
        assertEquals(3, resolveWebViewPagedCurrentPage(scrollXPx = targetX, viewportWidthPx = viewport, totalPages = total))
        assertEquals(75, resolveWebViewPagedProgressPercent(currentPage = 3, totalPages = total))
        assertEquals(3, resolveWebViewPagedPageFromPercent(progressPercent = 75, totalPages = total))
    }

    @Test
    fun `metrics json parser handles quoted evaluateJavascript payloads`() {
        val parsed = parseWebViewPagedMetricsJson(""""{\"w\":1000,\"sw\":3000,\"sx\":2000}"""")
        assertNotNull(parsed)
        assertEquals(3, parsed?.totalPages)
        assertEquals(2, parsed?.currentPage)
    }
}
