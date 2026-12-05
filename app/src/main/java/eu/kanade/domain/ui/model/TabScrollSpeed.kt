package eu.kanade.domain.ui.model

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import cafe.adriel.voyager.navigator.tab.Tab
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.tachiyomi.ui.browse.BrowseTab
import eu.kanade.tachiyomi.ui.history.HistoriesTab
import eu.kanade.tachiyomi.ui.home.HomeHubTab
import eu.kanade.tachiyomi.ui.library.anime.AnimeLibraryTab
import eu.kanade.tachiyomi.ui.library.manga.MangaLibraryTab
import eu.kanade.tachiyomi.ui.more.MoreTab
import eu.kanade.tachiyomi.ui.updates.UpdatesTab
import tachiyomi.core.common.preference.Preference

enum class AppTabScrollKey(
    val prefKey: String,
    val label: String,
) {
    HOME("tab_scroll_speed_home", "Home"),
    TITLES("tab_scroll_speed_titles", "Titles"),
    UPDATES("tab_scroll_speed_updates", "Updates"),
    HISTORY("tab_scroll_speed_history", "History"),
    BROWSE("tab_scroll_speed_browse", "Browse"),
    MORE("tab_scroll_speed_more", "More"),
}

object TabScrollSpeedConfig {
    const val MIN_PERCENT = 40
    const val MAX_PERCENT = 200
    const val DEFAULT_PERCENT = 100
    const val STEP_PERCENT = 10

    fun coercePercent(percent: Int): Int {
        return percent.coerceIn(MIN_PERCENT, MAX_PERCENT)
    }

    fun toScale(percent: Int): Float {
        return coercePercent(percent) / 100f
    }

    fun formatMultiplier(percent: Int): String {
        val coerced = coercePercent(percent)
        val scale = coerced / 100f
        return "${"%.2f".format(java.util.Locale.ROOT, scale).trimEnd('0').trimEnd('.')}x"
    }

    /**
     * Pure vertical pre-scroll consumption math for scaling drag delta before children consume it.
     */
    fun computePreScrollConsumedY(availableY: Float, scale: Float): Float {
        val clamped = scale.coerceIn(MIN_PERCENT / 100f, MAX_PERCENT / 100f)
        if (clamped == 1f || availableY == 0f) return 0f
        return availableY * (1f - clamped)
    }

    /**
     * Pure vertical post-scroll compensation so edge overscroll (e.g. pull-to-refresh) is not
     * artificially amplified when [scale] > 1f.
     */
    fun computePostScrollConsumedY(leftAvailableY: Float, scale: Float): Float {
        val clamped = scale.coerceIn(MIN_PERCENT / 100f, MAX_PERCENT / 100f)
        if (clamped <= 1f || leftAvailableY == 0f) return 0f
        return leftAvailableY * (1f - 1f / clamped)
    }

    fun computePreFlingConsumedY(availableVelocityY: Float, scale: Float): Float {
        val clamped = scale.coerceIn(MIN_PERCENT / 100f, MAX_PERCENT / 100f)
        if (clamped == 1f || availableVelocityY == 0f) return 0f
        return availableVelocityY * (1f - clamped)
    }

    fun computePostFlingConsumedY(leftVelocityY: Float, scale: Float): Float {
        val clamped = scale.coerceIn(MIN_PERCENT / 100f, MAX_PERCENT / 100f)
        if (clamped <= 1f || leftVelocityY == 0f) return 0f
        return leftVelocityY * (1f - 1f / clamped)
    }

    fun resolveTabKey(tab: Tab): AppTabScrollKey {
        return when (tab) {
            is HomeHubTab -> AppTabScrollKey.HOME
            is AnimeLibraryTab, is MangaLibraryTab -> AppTabScrollKey.TITLES
            is UpdatesTab -> AppTabScrollKey.UPDATES
            is HistoriesTab -> AppTabScrollKey.HISTORY
            is BrowseTab -> AppTabScrollKey.BROWSE
            is MoreTab -> AppTabScrollKey.MORE
            else -> AppTabScrollKey.HOME
        }
    }

    fun preferenceFor(uiPreferences: UiPreferences, key: AppTabScrollKey): Preference<Int> {
        return when (key) {
            AppTabScrollKey.HOME -> uiPreferences.tabScrollSpeedHome()
            AppTabScrollKey.TITLES -> uiPreferences.tabScrollSpeedTitles()
            AppTabScrollKey.UPDATES -> uiPreferences.tabScrollSpeedUpdates()
            AppTabScrollKey.HISTORY -> uiPreferences.tabScrollSpeedHistory()
            AppTabScrollKey.BROWSE -> uiPreferences.tabScrollSpeedBrowse()
            AppTabScrollKey.MORE -> uiPreferences.tabScrollSpeedMore()
        }
    }

    fun applyModifier(modifier: Modifier, scale: Float): Modifier = modifier.tabScrollSpeed(scale)
}

fun Modifier.tabScrollSpeed(scale: Float): Modifier {
    val clamped = scale.coerceIn(
        TabScrollSpeedConfig.MIN_PERCENT / 100f,
        TabScrollSpeedConfig.MAX_PERCENT / 100f,
    )
    if (clamped == 1f) return this

    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput) return Offset.Zero
            val consumedY = TabScrollSpeedConfig.computePreScrollConsumedY(available.y, clamped)
            return if (consumedY == 0f) Offset.Zero else Offset(0f, consumedY)
        }

        override fun onPostScroll(
            consumed: Offset,
            available: Offset,
            source: NestedScrollSource,
        ): Offset {
            if (source != NestedScrollSource.UserInput) return Offset.Zero
            val consumedY = TabScrollSpeedConfig.computePostScrollConsumedY(available.y, clamped)
            return if (consumedY == 0f) Offset.Zero else Offset(0f, consumedY)
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            val consumedY = TabScrollSpeedConfig.computePreFlingConsumedY(available.y, clamped)
            return if (consumedY == 0f) Velocity.Zero else Velocity(0f, consumedY)
        }

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            val consumedY = TabScrollSpeedConfig.computePostFlingConsumedY(available.y, clamped)
            return if (consumedY == 0f) Velocity.Zero else Velocity(0f, consumedY)
        }
    }
    return this.nestedScroll(connection)
}
