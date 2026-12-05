package eu.kanade.presentation.more.stats.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.presentation.achievement.components.formatMonthShortLabel
import eu.kanade.presentation.achievement.components.formatMonthYearLabel
import eu.kanade.presentation.theme.AuroraTheme
import kotlinx.coroutines.launch
import tachiyomi.domain.achievement.model.MonthStats
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import java.time.YearMonth
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SharedYearlyActivityGraph(
    yearlyStats: List<Pair<YearMonth, MonthStats>>,
    modifier: Modifier = Modifier,
) {
    val colors = AuroraTheme.colors
    val locale = LocalLocale.current.platformLocale

    val firstHalf = yearlyStats
        .filter { it.first.monthValue in 1..6 }
        .sortedBy { it.first.monthValue }
    val secondHalf = yearlyStats
        .filter { it.first.monthValue in 7..12 }
        .sortedBy { it.first.monthValue }

    val maxActivity = remember(yearlyStats) {
        yearlyStats.maxOfOrNull { it.second.totalActivity } ?: 1
    }.coerceAtLeast(1)

    val pagerState = rememberPagerState(pageCount = { 2 })

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(MR.strings.achievement_year_activity_title).uppercase(),
                color = colors.textPrimary,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp,
            )

            Text(
                text = when (pagerState.currentPage) {
                    0 -> stringResource(MR.strings.achievement_period_jan_jun).uppercase()
                    1 -> stringResource(MR.strings.achievement_period_jul_dec).uppercase()
                    else -> ""
                },
                color = colors.accent,
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.5.sp,
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(colors.surface.copy(alpha = 0.15f))
                .border(1.dp, Color.White.copy(alpha = 0.05f), RoundedCornerShape(20.dp))
                .padding(4.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                colors.surface.copy(alpha = 0.5f),
                                colors.surface.copy(alpha = 0.3f),
                            ),
                        ),
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                    .padding(16.dp),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxWidth(),
                    ) { page ->
                        val monthsToShow = when (page) {
                            0 -> firstHalf
                            1 -> secondHalf
                            else -> emptyList()
                        }
                        MonthBarChart(
                            months = monthsToShow,
                            maxActivity = maxActivity,
                            locale = locale,
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        repeat(2) { index ->
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 3.dp)
                                    .size(width = 12.dp, height = 2.dp)
                                    .background(
                                        color = if (pagerState.currentPage == index) {
                                            colors.accent
                                        } else {
                                            colors.textSecondary.copy(alpha = 0.2f)
                                        },
                                        shape = RoundedCornerShape(1.dp),
                                    ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthBarChart(
    months: List<Pair<YearMonth, MonthStats>>,
    maxActivity: Int,
    locale: Locale,
    modifier: Modifier = Modifier,
) {
    var animationStarted by remember { mutableStateOf(false) }
    val animationProgress by animateFloatAsState(
        targetValue = if (animationStarted) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow,
        ),
        label = "activity_animation",
    )

    LaunchedEffect(months) {
        animationStarted = true
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(180.dp)
            .drawBehind {
                val strokeWidth = 1.dp.toPx()
                val gridColor = Color.White.copy(alpha = 0.03f)
                drawLine(gridColor, Offset(0f, size.height * 0.25f), Offset(size.width, size.height * 0.25f), strokeWidth)
                drawLine(gridColor, Offset(0f, size.height * 0.5f), Offset(size.width, size.height * 0.5f), strokeWidth)
                drawLine(gridColor, Offset(0f, size.height * 0.75f), Offset(size.width, size.height * 0.75f), strokeWidth)
            },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
    ) {
        months.forEachIndexed { index, (month, stats) ->
            val heightFraction = calculateHeightFraction(
                activity = stats.totalActivity,
                maxActivity = maxActivity,
            )
            ActivityBar(
                month = month,
                stats = stats,
                heightFraction = heightFraction,
                animationProgress = animationProgress,
                index = index,
                totalItems = months.size.coerceAtLeast(1),
                locale = locale,
            )
        }
    }
}

private fun calculateHeightFraction(activity: Int, maxActivity: Int): Float {
    if (maxActivity == 0) return 0.05f
    return (activity.toFloat() / maxActivity).coerceIn(0.05f, 0.75f)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActivityBar(
    month: YearMonth,
    stats: MonthStats,
    heightFraction: Float,
    animationProgress: Float,
    index: Int,
    totalItems: Int,
    locale: Locale,
) {
    val colors = AuroraTheme.colors
    val coroutineScope = rememberCoroutineScope()

    val staggerDelay = (index.toFloat() / totalItems).coerceIn(0f, 0.9f)
    val barAnimationProgress = ((animationProgress - staggerDelay) / (1f - staggerDelay)).coerceIn(0f, 1f)
    val animatedHeight = (heightFraction * barAnimationProgress).coerceIn(0.05f, 1f)

    val tooltipState = rememberTooltipState()
    var isHighlighted by remember { mutableStateOf(false) }
    val barColor by animateColorAsState(
        targetValue = if (isHighlighted) colors.accent else colors.accent.copy(alpha = 0.7f),
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "bar_color",
    )
    val monthLabel = remember(month, locale) { formatMonthShortLabel(month, locale) }

    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = {
            PlainTooltip(
                containerColor = colors.surface,
                contentColor = colors.textPrimary,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.border(1.dp, colors.divider, RoundedCornerShape(12.dp)),
            ) {
                ActivityTooltipContent(month = month, stats = stats, locale = locale)
            }
        },
        state = tooltipState,
        modifier = Modifier.width(24.dp),
    ) {
        val activityBarDescription = stringResource(MR.strings.achievement_activity_bar_a11y, month.month.name)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.semantics { contentDescription = activityBarDescription },
        ) {
            Box(
                modifier = Modifier
                    .width(8.dp)
                    .fillMaxHeight(animatedHeight)
                    .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                    .background(
                        brush = Brush.verticalGradient(
                            colors = listOf(barColor, barColor.copy(alpha = 0.3f)),
                        ),
                    )
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onLongPress = {
                                isHighlighted = true
                                coroutineScope.launch { tooltipState.show() }
                            },
                            onPress = {
                                tryAwaitRelease()
                                isHighlighted = false
                                coroutineScope.launch { tooltipState.dismiss() }
                            },
                        )
                    },
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = monthLabel.uppercase(),
                color = if (isHighlighted) colors.accent else colors.textSecondary.copy(alpha = 0.5f),
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ActivityTooltipContent(
    month: YearMonth,
    stats: MonthStats,
    locale: Locale,
) {
    val colors = AuroraTheme.colors
    val monthName = remember(month, locale) { formatMonthYearLabel(month, locale) }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(8.dp),
    ) {
        Text(
            text = monthName,
            color = colors.textPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
        )
        Spacer(modifier = Modifier.height(4.dp))
        if (stats.totalActivity > 0) {
            Text(
                text = stringResource(MR.strings.achievement_stat_total, stats.totalActivity),
                color = colors.accent,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
            )
        }
        if (stats.chaptersRead > 0) {
            Text(
                text = stringResource(MR.strings.achievement_stat_chapters, stats.chaptersRead),
                color = colors.textSecondary,
                fontSize = 11.sp,
            )
        }
        if (stats.episodesWatched > 0) {
            Text(
                text = stringResource(MR.strings.achievement_stat_episodes, stats.episodesWatched),
                color = colors.progressCyan,
                fontSize = 11.sp,
            )
        }
        if (stats.timeInAppMinutes > 0) {
            val hours = stats.timeInAppMinutes / 60
            val minutes = stats.timeInAppMinutes % 60
            val timeText = if (hours > 0) {
                stringResource(MR.strings.achievement_hours_minutes_alt, hours, minutes)
            } else {
                stringResource(MR.strings.achievement_minutes_alt, minutes)
            }
            Text(
                text = stringResource(MR.strings.achievement_stat_time, timeText),
                color = colors.textSecondary,
                fontSize = 11.sp,
            )
        }
        if (stats.totalActivity == 0) {
            Text(
                text = stringResource(MR.strings.achievement_no_activity),
                color = colors.textSecondary.copy(alpha = 0.7f),
                fontSize = 11.sp,
            )
        }
    }
}

private val MonthStats.totalActivity: Int
    get() = chaptersRead + episodesWatched
