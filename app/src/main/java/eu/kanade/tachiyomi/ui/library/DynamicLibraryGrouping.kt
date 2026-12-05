package eu.kanade.tachiyomi.ui.library

import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.toPersistentList
import kotlinx.collections.immutable.toPersistentMap
import tachiyomi.domain.category.model.Category
import kotlin.math.absoluteValue

internal fun <T> buildDynamicTagCategories(
    items: List<T>,
    sortFlags: Long,
    genresOf: (T) -> List<String>?,
): Map<Category, PersistentList<T>> {
    val byTag = LinkedHashMap<String, MutableList<T>>()
    val untagged = mutableListOf<T>()
    items.forEach { item ->
        val cleanTags = genresOf(item)
            .orEmpty()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
        if (cleanTags.isEmpty()) {
            untagged.add(item)
        } else {
            cleanTags.forEach { tag ->
                byTag.getOrPut(tag) { mutableListOf() }.add(item)
            }
        }
    }

    val result = LinkedHashMap<Category, PersistentList<T>>()
    byTag.entries
        .sortedBy { it.key.lowercase() }
        .forEachIndexed { index, (tag, tagItems) ->
            val categoryId = -(tag.lowercase().hashCode().toLong().absoluteValue + 10_000L)
            result[
                Category(
                    id = categoryId,
                    name = tag,
                    order = index.toLong(),
                    flags = sortFlags,
                    hidden = false,
                    hiddenFromHomeHub = false,
                ),
            ] = tagItems.toPersistentList()
        }
    if (untagged.isNotEmpty()) {
        result[
            Category(
                id = -9_999L,
                name = "Untagged",
                order = Long.MAX_VALUE / 2,
                flags = sortFlags,
                hidden = false,
                hiddenFromHomeHub = false,
            ),
        ] = untagged.toPersistentList()
    }
    return result
}

internal fun <T> buildDynamicProgressCategories(
    items: List<T>,
    sortFlags: Long,
    hasStartedOf: (T) -> Boolean,
    remainingCountOf: (T) -> Long,
    totalCountOf: (T) -> Long,
): PersistentMap<Category, PersistentList<T>> {
    val unstarted = mutableListOf<T>()
    val inProgress = mutableListOf<T>()
    val caughtUp = mutableListOf<T>()

    items.forEach { item ->
        val total = totalCountOf(item)
        val remaining = remainingCountOf(item)
        val started = hasStartedOf(item)
        when {
            total > 0L && remaining <= 0L -> caughtUp.add(item)
            started || (total > 0L && remaining in 1 until total) -> inProgress.add(item)
            else -> unstarted.add(item)
        }
    }

    val result = LinkedHashMap<Category, PersistentList<T>>()
    if (inProgress.isNotEmpty()) {
        result[Category(id = -31L, name = "In progress", order = -31L, flags = sortFlags, hidden = false, hiddenFromHomeHub = false)] =
            inProgress.toPersistentList()
    }
    if (unstarted.isNotEmpty()) {
        result[Category(id = -30L, name = "Unstarted", order = -30L, flags = sortFlags, hidden = false, hiddenFromHomeHub = false)] =
            unstarted.toPersistentList()
    }
    if (caughtUp.isNotEmpty()) {
        result[Category(id = -32L, name = "Caught up", order = -32L, flags = sortFlags, hidden = false, hiddenFromHomeHub = false)] =
            caughtUp.toPersistentList()
    }
    return result.toPersistentMap()
}

internal fun <T> buildDynamicCreatorCategories(
    items: List<T>,
    sortFlags: Long,
    creatorOf: (T) -> String?,
): PersistentMap<Category, PersistentList<T>> {
    val byCreator = LinkedHashMap<String, MutableList<T>>()
    items.forEach { item ->
        val creator = creatorOf(item)?.trim().takeUnless { it.isNullOrBlank() } ?: "Unknown"
        byCreator.getOrPut(creator) { mutableListOf() }.add(item)
    }

    return byCreator.entries
        .sortedWith(compareBy<Map.Entry<String, MutableList<T>>> { it.key == "Unknown" }.thenBy { it.key.lowercase() })
        .mapIndexed { index, (creator, creatorItems) ->
            val categoryId = if (creator == "Unknown") {
                -49_999L
            } else {
                -(creator.lowercase().hashCode().toLong().absoluteValue + 50_000L)
            }
            Category(
                id = categoryId,
                name = creator,
                order = index.toLong(),
                flags = sortFlags,
                hidden = false,
                hiddenFromHomeHub = false,
            ) to creatorItems.toPersistentList()
        }
        .toMap()
        .toPersistentMap()
}

internal fun formatLibraryTrackerScore(
    scores: List<Double>,
    fallbackScore100: Double? = null,
): String? {
    val best = scores.filter { it > 0.0 }.maxOrNull()
        ?: fallbackScore100?.takeIf { it > 0.0 }?.let { it / 10.0 }
        ?: return null
    val normalized = if (best > 10.0) best / 10.0 else best
    val roundedTenth = kotlin.math.round(normalized * 10.0) / 10.0
    return if (roundedTenth % 1.0 == 0.0) {
        roundedTenth.toInt().toString()
    } else {
        "%.1f".format(java.util.Locale.US, roundedTenth)
    }
}
