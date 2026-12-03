package eu.kanade.tachiyomi.ui.reader.translation

import androidx.compose.runtime.Immutable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull

@Immutable
data class MangaPageTranslationKey(
    val chapterId: Long,
    val pageIndex: Int,
    val targetLanguage: String,
)

/** Normalized 0..1000 bounding box with translated text for a speech bubble or caption. */
@Immutable
data class MangaTranslatedRegion(
    val ymin: Int,
    val xmin: Int,
    val ymax: Int,
    val xmax: Int,
    val text: String,
)

@Immutable
data class MangaPageTranslationState(
    val chapterId: Long? = null,
    val pageIndex: Int = -1,
    val targetLanguage: String = "",
    val isTranslating: Boolean = false,
    val overlayVisible: Boolean = false,
    val regions: List<MangaTranslatedRegion> = emptyList(),
    val errorMessage: String? = null,
)

internal fun stripMarkdownCodeFences(raw: String): String {
    val trimmed = raw.trim()
    if (!trimmed.startsWith("```")) return trimmed
    val firstNewline = trimmed.indexOf('\n')
    val bodyStart = if (firstNewline >= 0) firstNewline + 1 else 3
    val lastFence = trimmed.lastIndexOf("```")
    return if (lastFence > bodyStart) {
        trimmed.substring(bodyStart, lastFence).trim()
    } else {
        trimmed.substring(bodyStart).trim()
    }
}

internal fun extractJsonPayloadSubstring(raw: String): String {
    val cleaned = stripMarkdownCodeFences(raw)
    val arrayStart = cleaned.indexOf('[')
    val arrayEnd = cleaned.lastIndexOf(']')
    val objectStart = cleaned.indexOf('{')
    val objectEnd = cleaned.lastIndexOf('}')

    return when {
        objectStart in 0 until arrayStart && objectEnd > objectStart -> {
            cleaned.substring(objectStart, objectEnd + 1)
        }
        arrayStart >= 0 && arrayEnd > arrayStart -> {
            cleaned.substring(arrayStart, arrayEnd + 1)
        }
        objectStart >= 0 && objectEnd > objectStart -> {
            cleaned.substring(objectStart, objectEnd + 1)
        }
        else -> cleaned
    }
}

private fun JsonPrimitive?.toNormalizedCoord(): Int? {
    if (this == null) return null
    val intVal = intOrNull ?: floatOrNull?.toInt() ?: return null
    return intVal.coerceIn(0, 1000)
}

internal fun parseTranslatedPageRegions(
    rawText: String,
    json: Json = Json { ignoreUnknownKeys = true; isLenient = true },
): List<MangaTranslatedRegion> {
    if (rawText.isBlank()) return emptyList()
    val payloadText = extractJsonPayloadSubstring(rawText)
    val element = runCatching { json.parseToJsonElement(payloadText) }.getOrNull() ?: return emptyList()
    val array = when (element) {
        is JsonArray -> element
        is JsonObject -> {
            (element["regions"] as? JsonArray)
                ?: (element["bubbles"] as? JsonArray)
                ?: (element["items"] as? JsonArray)
                ?: (element["translations"] as? JsonArray)
                ?: return emptyList()
        }
        else -> return emptyList()
    }

    return array.mapNotNull { entry ->
        val obj = entry as? JsonObject ?: return@mapNotNull null
        val text = (
            (obj["text"] as? JsonPrimitive)?.contentOrNull
                ?: (obj["translation"] as? JsonPrimitive)?.contentOrNull
                ?: (obj["translated_text"] as? JsonPrimitive)?.contentOrNull
                ?: (obj["translated"] as? JsonPrimitive)?.contentOrNull
            )?.trim()
        if (text.isNullOrBlank()) return@mapNotNull null

        val box2d = obj["box_2d"] as? JsonArray
        val rawYmin: Int
        val rawXmin: Int
        val rawYmax: Int
        val rawXmax: Int
        if (box2d != null && box2d.size >= 4) {
            rawYmin = (box2d[0] as? JsonPrimitive).toNormalizedCoord() ?: return@mapNotNull null
            rawXmin = (box2d[1] as? JsonPrimitive).toNormalizedCoord() ?: return@mapNotNull null
            rawYmax = (box2d[2] as? JsonPrimitive).toNormalizedCoord() ?: return@mapNotNull null
            rawXmax = (box2d[3] as? JsonPrimitive).toNormalizedCoord() ?: return@mapNotNull null
        } else {
            rawYmin = (obj["ymin"] as? JsonPrimitive).toNormalizedCoord() ?: return@mapNotNull null
            rawXmin = (obj["xmin"] as? JsonPrimitive).toNormalizedCoord() ?: return@mapNotNull null
            rawYmax = (obj["ymax"] as? JsonPrimitive).toNormalizedCoord() ?: return@mapNotNull null
            rawXmax = (obj["xmax"] as? JsonPrimitive).toNormalizedCoord() ?: return@mapNotNull null
        }

        val ymin = minOf(rawYmin, rawYmax).coerceIn(0, 960)
        val xmin = minOf(rawXmin, rawXmax).coerceIn(0, 940)
        val ymax = maxOf(rawYmin, rawYmax, ymin + 40).coerceAtMost(1000)
        val xmax = maxOf(rawXmin, rawXmax, xmin + 60).coerceAtMost(1000)

        MangaTranslatedRegion(
            ymin = ymin,
            xmin = xmin,
            ymax = ymax,
            xmax = xmax,
            text = text,
        )
    }
}
