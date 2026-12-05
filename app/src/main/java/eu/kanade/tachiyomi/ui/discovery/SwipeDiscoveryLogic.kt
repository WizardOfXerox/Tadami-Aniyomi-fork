package eu.kanade.tachiyomi.ui.discovery

import tachiyomi.domain.discovery.model.DiscoveryReleaseStatus
import tachiyomi.domain.discovery.model.DiscoverySuggestion

data class SwipeStack(
    val cards: List<DiscoverySuggestion> = emptyList(),
    val index: Int = 0,
) {
    val current: DiscoverySuggestion? get() = cards.getOrNull(index)

    val remaining: Int get() = (cards.size - index).coerceAtLeast(0)

    val finished: Boolean get() = index >= cards.size

    fun advance(): SwipeStack = copy(index = (index + 1).coerceAtMost(cards.size))

    fun rewind(): SwipeStack = copy(index = (index - 1).coerceAtLeast(0))

    fun window(count: Int = SwipeLogic.PREFETCH): List<DiscoverySuggestion> =
        cards.drop(index).take(count.coerceAtLeast(1))
}

object SwipeLogic {

    const val MAX_CARDS = 30
    const val PREFETCH = 3

    fun stack(cards: List<DiscoverySuggestion>): SwipeStack = SwipeStack(cards.take(MAX_CARDS))

    fun rating(raw: Double?): Double? {
        val value = raw ?: return null
        if (value <= 0.0 || value > 10.0) return null
        return kotlin.math.round(value * 10.0) / 10.0
    }

    fun ratingText(raw: Double?): String? = rating(raw)?.let { value ->
        val tenths = kotlin.math.round(value * 10.0).toInt()
        (tenths / 10).toString() + "." + (tenths % 10).toString()
    }

    fun statusKey(status: DiscoveryReleaseStatus?): String? = when (status) {
        DiscoveryReleaseStatus.ONGOING -> "ongoing"
        DiscoveryReleaseStatus.FINISHED -> "finished"
        DiscoveryReleaseStatus.ANONS -> "anons"
        DiscoveryReleaseStatus.PAUSED -> "paused"
        null -> null
    }

    fun sourceLabel(provider: String?): String = when {
        provider.isNullOrBlank() -> ""
        provider.contains("shikimori", ignoreCase = true) -> "Shikimori"
        provider.contains("jikan", ignoreCase = true) || provider.contains("mal", ignoreCase = true) -> "MAL"
        provider.contains("anilist", ignoreCase = true) -> "AniList"
        else -> ""
    }

    fun countsAsExposure(visibleFraction: Float, millis: Long): Boolean =
        visibleFraction >= 0.5f && millis >= 1_000L
}
