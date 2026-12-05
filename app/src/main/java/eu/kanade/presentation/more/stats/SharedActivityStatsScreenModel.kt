package eu.kanade.presentation.more.stats

import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import tachiyomi.domain.achievement.model.DayActivity
import tachiyomi.domain.achievement.model.MonthStats
import tachiyomi.domain.achievement.repository.ActivityDataRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class SharedActivityStatsScreenModel(
    private val activityDataRepository: ActivityDataRepository = Injekt.get(),
) : ScreenModel {

    val state: StateFlow<SharedActivityStatsState> = activityDataRepository
        .getActivityData(days = 365)
        .mapLatest { activities ->
            val currentMonth = runCatching { activityDataRepository.getCurrentMonthStats() }
                .getOrDefault(MonthStats(0, 0, 0, 0))
            val previousMonth = runCatching { activityDataRepository.getPreviousMonthStats() }
                .getOrDefault(MonthStats(0, 0, 0, 0))
            val yearly = runCatching { activityDataRepository.getLastTwelveMonthsStats() }
                .getOrDefault(emptyList())
            SharedActivityStatsState(
                currentStreak = calculateStreak(activities),
                currentMonthStats = currentMonth,
                previousMonthStats = previousMonth,
                yearlyStats = yearly,
            )
        }
        .stateIn(screenModelScope, SharingStarted.WhileSubscribed(5000), SharedActivityStatsState())

    private fun calculateStreak(activities: List<DayActivity>): Int {
        if (activities.isEmpty()) return 0
        var streak = 0
        val descending = activities.asReversed()
        val startIndex = if (descending.first().level > 0) 0 else 1
        for (i in startIndex until descending.size) {
            if (descending[i].level > 0) {
                streak++
            } else {
                break
            }
        }
        return streak
    }
}

data class SharedActivityStatsState(
    val currentStreak: Int = 0,
    val currentMonthStats: MonthStats = MonthStats(0, 0, 0, 0),
    val previousMonthStats: MonthStats = MonthStats(0, 0, 0, 0),
    val yearlyStats: List<Pair<YearMonth, MonthStats>> = emptyList(),
)
