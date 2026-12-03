package eu.kanade.presentation.reader.novel

import android.webkit.WebView
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

internal fun isWebViewPagedModeActive(
    showWebView: Boolean,
    pageReaderEnabled: Boolean,
    isBookMode: Boolean,
): Boolean = showWebView && pageReaderEnabled && !isBookMode

internal data class WebViewPagedMetrics(
    val viewportWidthPx: Int,
    val scrollWidthPx: Int,
    val scrollXPx: Int,
    val totalPages: Int,
    val currentPage: Int,
)

internal fun resolveWebViewPagedTotalPages(
    scrollWidthPx: Int,
    viewportWidthPx: Int,
): Int {
    if (viewportWidthPx <= 0 || scrollWidthPx <= 0) return 1
    val subpixelTolerancePx = min(4, viewportWidthPx / 10).coerceAtLeast(1)
    if (scrollWidthPx <= viewportWidthPx + subpixelTolerancePx) return 1
    return ceil((scrollWidthPx - subpixelTolerancePx).toDouble() / viewportWidthPx.toDouble())
        .toInt()
        .coerceAtLeast(1)
}

internal fun resolveWebViewPagedCurrentPage(
    scrollXPx: Int,
    viewportWidthPx: Int,
    totalPages: Int,
): Int {
    if (viewportWidthPx <= 0 || totalPages <= 1) return 0
    return (scrollXPx.toFloat() / viewportWidthPx.toFloat())
        .roundToInt()
        .coerceIn(0, totalPages - 1)
}

internal fun resolveWebViewPagedTargetScrollX(
    pageIndex: Int,
    viewportWidthPx: Int,
    totalPages: Int,
): Int {
    if (viewportWidthPx <= 0 || totalPages <= 1) return 0
    return pageIndex.coerceIn(0, totalPages - 1) * viewportWidthPx
}

internal fun resolveWebViewPagedProgressPercent(
    currentPage: Int,
    totalPages: Int,
): Int {
    if (totalPages <= 1) return 100
    val safePage = currentPage.coerceIn(0, totalPages - 1)
    return ((safePage.toFloat() / (totalPages - 1).toFloat()) * 100f)
        .roundToInt()
        .coerceIn(0, 100)
}

internal fun resolveWebViewPagedPageFromPercent(
    progressPercent: Int,
    totalPages: Int,
): Int {
    if (totalPages <= 1) return 0
    return ((progressPercent.coerceIn(0, 100) / 100f) * (totalPages - 1).toFloat())
        .roundToInt()
        .coerceIn(0, totalPages - 1)
}

private val pagedMetricsJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

internal fun parseWebViewPagedMetricsJson(rawResult: String?): WebViewPagedMetrics? {
    if (rawResult.isNullOrBlank() || rawResult == "null") return null
    return runCatching {
        val firstElement = pagedMetricsJson.parseToJsonElement(rawResult)
        val obj = when (firstElement) {
            is JsonObject -> firstElement
            is JsonPrimitive -> {
                val inner = firstElement.contentOrNull ?: return null
                pagedMetricsJson.parseToJsonElement(inner) as? JsonObject ?: return null
            }
            else -> return null
        }
        val viewportWidthPx = (obj["w"] as? JsonPrimitive)?.intOrNull ?: 0
        val scrollWidthPx = (obj["sw"] as? JsonPrimitive)?.intOrNull ?: 0
        val scrollXPx = (obj["sx"] as? JsonPrimitive)?.intOrNull ?: 0
        if (viewportWidthPx <= 0) return null
        val totalPages = resolveWebViewPagedTotalPages(
            scrollWidthPx = scrollWidthPx,
            viewportWidthPx = viewportWidthPx,
        )
        val currentPage = resolveWebViewPagedCurrentPage(
            scrollXPx = scrollXPx,
            viewportWidthPx = viewportWidthPx,
            totalPages = totalPages,
        )
        WebViewPagedMetrics(
            viewportWidthPx = viewportWidthPx,
            scrollWidthPx = scrollWidthPx,
            scrollXPx = scrollXPx,
            totalPages = totalPages,
            currentPage = currentPage,
        )
    }.getOrNull()
}

internal fun WebView.queryWebViewPagedMetrics(onResult: (WebViewPagedMetrics?) -> Unit) {
    if (!settings.javaScriptEnabled) {
        onResult(
            if (width > 0) {
                WebViewPagedMetrics(
                    viewportWidthPx = width,
                    scrollWidthPx = width,
                    scrollXPx = scrollX,
                    totalPages = 1,
                    currentPage = 0,
                )
            } else {
                null
            },
        )
        return
    }
    evaluateJavascript(
        """
        (function() {
            var w = window.innerWidth || (document.documentElement ? document.documentElement.clientWidth : 0) || 0;
            var sw = Math.max(
                document.documentElement ? document.documentElement.scrollWidth : 0,
                document.body ? document.body.scrollWidth : 0,
                w
            );
            var sx = Math.max(
                window.scrollX || 0,
                document.documentElement ? document.documentElement.scrollLeft : 0
            );
            return JSON.stringify({ w: Math.round(w), sw: Math.round(sw), sx: Math.round(sx) });
        })();
        """.trimIndent(),
    ) { raw ->
        onResult(parseWebViewPagedMetricsJson(raw))
    }
}

internal fun WebView.scrollToWebViewPagedColumn(
    pageIndex: Int,
    totalPages: Int,
    smooth: Boolean = true,
    onSettled: ((WebViewPagedMetrics?) -> Unit)? = null,
) {
    if (!settings.javaScriptEnabled) {
        val targetX = resolveWebViewPagedTargetScrollX(pageIndex, width, totalPages)
        scrollTo(targetX, 0)
        queryWebViewPagedMetrics { metrics -> onSettled?.invoke(metrics) }
        return
    }
    evaluateJavascript(
        """
        (function() {
            var w = window.innerWidth || (document.documentElement ? document.documentElement.clientWidth : 0) || 0;
            var sw = Math.max(
                document.documentElement ? document.documentElement.scrollWidth : 0,
                document.body ? document.body.scrollWidth : 0,
                w
            );
            var total = w > 0 ? Math.max(1, Math.ceil(Math.max(0, sw - 4) / w)) : 1;
            var clamped = Math.max(0, Math.min(total - 1, $pageIndex));
            var targetX = Math.round(clamped * w);
            window.scrollTo({ left: targetX, top: 0, behavior: '${if (smooth) "smooth" else "auto"}' });
            return JSON.stringify({ w: Math.round(w), sw: Math.round(sw), sx: Math.round(targetX) });
        })();
        """.trimIndent(),
    ) { raw ->
        onSettled?.invoke(parseWebViewPagedMetricsJson(raw))
    }
}
