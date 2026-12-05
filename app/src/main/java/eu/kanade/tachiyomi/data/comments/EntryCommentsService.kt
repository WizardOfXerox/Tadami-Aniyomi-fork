package eu.kanade.tachiyomi.data.comments

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.POST
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.network.jsonMime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.RequestBody.Companion.toRequestBody
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

enum class CommentMediaKind {
    MANGA,
    ANIME,
    NOVEL,
}

sealed interface CommentTextSegment {
    data class Plain(val text: String) : CommentTextSegment
    data class Spoiler(val text: String) : CommentTextSegment
}

data class EntryCommentItem(
    val id: String,
    val provider: String,
    val author: String,
    val score: Int?,
    val headline: String?,
    val segments: List<CommentTextSegment>,
    val url: String?,
    val containsSpoilers: Boolean,
)

data class EntryCommentsFetchResult(
    val items: List<EntryCommentItem>,
    val portalUrls: Map<String, String>,
)

/**
 * Splits AniList `[spoiler]...[/spoiler]` and `~!...!~` markers into revealable segments
 * while normalizing lightweight markdown/HTML entities for clean Compose rendering.
 */
internal fun parseCommentSpoilerSegments(rawBody: String): List<CommentTextSegment> {
    if (rawBody.isBlank()) return emptyList()
    val cleaned = rawBody
        .replace("\r\n", "\n")
        .replace(Regex("</?(?:br|p)\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("<[^>]+>"), "")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#039;", "'")
        .trim()

    val spoilerPattern = Regex(
        """\[spoiler](.*?)\[/spoiler]|~!(.*?)!~""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )

    val result = mutableListOf<CommentTextSegment>()
    var cursor = 0
    for (match in spoilerPattern.findAll(cleaned)) {
        if (match.range.first > cursor) {
            val plain = cleaned.substring(cursor, match.range.first).trim()
            if (plain.isNotEmpty()) {
                result.add(CommentTextSegment.Plain(plain))
            }
        }
        val spoilerText = (match.groupValues[1].ifEmpty { match.groupValues[2] }).trim()
        if (spoilerText.isNotEmpty()) {
            result.add(CommentTextSegment.Spoiler(spoilerText))
        }
        cursor = match.range.last + 1
    }
    if (cursor < cleaned.length) {
        val tail = cleaned.substring(cursor).trim()
        if (tail.isNotEmpty()) {
            result.add(CommentTextSegment.Plain(tail))
        }
    }
    if (result.isEmpty() && cleaned.isNotEmpty()) {
        result.add(CommentTextSegment.Plain(cleaned))
    }
    return result
}

class EntryCommentsService(
    private val network: NetworkHelper = Injekt.get(),
    private val json: Json = Injekt.get(),
) {

    suspend fun fetchComments(
        title: String,
        mediaKind: CommentMediaKind,
    ): EntryCommentsFetchResult = withContext(Dispatchers.IO) {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) {
            return@withContext EntryCommentsFetchResult(emptyList(), emptyMap())
        }

        val aniListDeferred = async { runCatching { fetchAniListReviews(cleanTitle, mediaKind) }.getOrNull() }
        val jikanDeferred = async { runCatching { fetchJikanReviews(cleanTitle, mediaKind) }.getOrNull() }

        val aniList = aniListDeferred.await()
        val jikan = jikanDeferred.await()

        val portalUrls = buildMap {
            aniList?.first?.let { put("AniList", it) }
            jikan?.first?.let { put("MyAnimeList", it) }
        }
        val combined = buildList {
            addAll(aniList?.second.orEmpty())
            addAll(jikan?.second.orEmpty())
        }

        EntryCommentsFetchResult(
            items = combined,
            portalUrls = portalUrls,
        )
    }

    private suspend fun fetchAniListReviews(
        title: String,
        mediaKind: CommentMediaKind,
    ): Pair<String?, List<EntryCommentItem>> {
        val aniType = if (mediaKind == CommentMediaKind.ANIME) "ANIME" else "MANGA"
        val query = """
            query (${'$'}search: String!, ${'$'}type: MediaType!) {
              Media(search: ${'$'}search, type: ${'$'}type) {
                id
                siteUrl
                reviews(sort: RATING_DESC, perPage: 10) {
                  nodes {
                    id
                    summary
                    body(asHtml: false)
                    score
                    siteUrl
                    user {
                      name
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val payload = buildJsonObject {
            put("query", query)
            put(
                "variables",
                buildJsonObject {
                    put("search", title)
                    put("type", aniType)
                },
            )
        }

        val response = network.client.newCall(
            POST(
                url = "https://graphql.anilist.co/",
                body = payload.toString().toRequestBody(jsonMime),
            ),
        ).awaitSuccess()

        val root = json.decodeFromString(JsonObject.serializer(), response.body.string())
        val media = root["data"]?.jsonObject?.get("Media")?.jsonObject ?: return null to emptyList()
        val siteUrl = media["siteUrl"]?.jsonPrimitive?.contentOrNull
        val nodes = media["reviews"]?.jsonObject?.get("nodes")?.jsonArray ?: return siteUrl to emptyList()

        val items = nodes.mapNotNull { elem ->
            val obj = elem.jsonObject
            val id = obj["id"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val author = obj["user"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull ?: "AniList user"
            val summary = obj["summary"]?.jsonPrimitive?.contentOrNull
            val body = obj["body"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val score = obj["score"]?.jsonPrimitive?.intOrNull
            val url = obj["siteUrl"]?.jsonPrimitive?.contentOrNull ?: siteUrl
            val segments = parseCommentSpoilerSegments(body)
            if (segments.isEmpty() && summary.isNullOrBlank()) return@mapNotNull null
            EntryCommentItem(
                id = "al-$id",
                provider = "AniList",
                author = author,
                score = score,
                headline = summary,
                segments = segments,
                url = url,
                containsSpoilers = segments.any { it is CommentTextSegment.Spoiler },
            )
        }
        return siteUrl to items
    }

    private suspend fun fetchJikanReviews(
        title: String,
        mediaKind: CommentMediaKind,
    ): Pair<String?, List<EntryCommentItem>> {
        val kindPath = if (mediaKind == CommentMediaKind.ANIME) "anime" else "manga"
        val searchUrl = "https://api.jikan.moe/v4/$kindPath".toHttpUrl().newBuilder()
            .addQueryParameter("q", title)
            .addQueryParameter("limit", "1")
            .build()
            .toString()

        val searchResp = network.client.newCall(GET(searchUrl)).awaitSuccess()
        val searchJson = json.decodeFromString(JsonObject.serializer(), searchResp.body.string())
        val firstMatch = searchJson["data"]?.jsonArray?.firstOrNull()?.jsonObject ?: return null to emptyList()
        val malId = firstMatch["mal_id"]?.jsonPrimitive?.intOrNull ?: return null to emptyList()
        val entryUrl = firstMatch["url"]?.jsonPrimitive?.contentOrNull

        val reviewsUrl = "https://api.jikan.moe/v4/$kindPath/$malId/reviews?preliminary=true"
        val revResp = network.client.newCall(GET(reviewsUrl)).awaitSuccess()
        val revJson = json.decodeFromString(JsonObject.serializer(), revResp.body.string())
        val data = revJson["data"]?.jsonArray ?: return entryUrl to emptyList()

        val items = data.take(10).mapNotNull { elem ->
            val obj = elem.jsonObject
            val malRevId = obj["mal_id"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val author = obj["user"]?.jsonObject?.get("username")?.jsonPrimitive?.contentOrNull ?: "MAL user"
            val score = obj["score"]?.jsonPrimitive?.intOrNull?.let { it * 10 }
            val isSpoiler = obj["is_spoiler"]?.jsonPrimitive?.booleanOrNull == true
            val tags = obj["tags"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }?.joinToString(" • ")
            val reviewText = obj["review"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val url = obj["url"]?.jsonPrimitive?.contentOrNull ?: entryUrl
            val segments = if (isSpoiler && reviewText.isNotBlank()) {
                listOf(CommentTextSegment.Spoiler(reviewText))
            } else {
                parseCommentSpoilerSegments(reviewText)
            }
            if (segments.isEmpty()) return@mapNotNull null
            EntryCommentItem(
                id = "mal-$malRevId",
                provider = "MyAnimeList",
                author = author,
                score = score,
                headline = tags?.takeIf { it.isNotBlank() },
                segments = segments,
                url = url,
                containsSpoilers = isSpoiler || segments.any { it is CommentTextSegment.Spoiler },
            )
        }
        return entryUrl to items
    }
}
