package eu.kanade.presentation.updates

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.entries.components.ItemCover
import tachiyomi.domain.entries.EntryCover
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.i18n.stringResource
import java.time.LocalDate

internal sealed interface ClassicGroupedEntry<out T> {
    data class DateHeader(val date: LocalDate) : ClassicGroupedEntry<Nothing>
    data class SeriesGroup(
        val key: String,
        val title: String,
        val coverData: EntryCover,
        val count: Int,
    ) : ClassicGroupedEntry<Nothing>
    data class SingleItem<T>(val item: T) : ClassicGroupedEntry<T>
}

internal fun <M, T> buildClassicGroupedFromUiModels(
    uiModels: List<M>,
    dateOfHeader: (M) -> LocalDate?,
    itemOf: (M) -> T?,
    groupBySeries: Boolean,
    expandedKeys: Map<String, Boolean>,
    entryIdOf: (T) -> Long,
    titleOf: (T) -> String,
    coverOf: (T) -> EntryCover,
): List<ClassicGroupedEntry<T>> {
    var currentDate: LocalDate = LocalDate.now()
    val datedItems = mutableListOf<Pair<LocalDate, T>>()
    uiModels.forEach { model ->
        val headerDate = dateOfHeader(model)
        if (headerDate != null) {
            currentDate = headerDate
        } else {
            itemOf(model)?.let { datedItems += currentDate to it }
        }
    }
    return buildClassicGroupedUpdateEntries(
        items = datedItems,
        groupBySeries = groupBySeries,
        expandedKeys = expandedKeys,
        dateOf = { it.first },
        entryIdOf = { entryIdOf(it.second) },
        titleOf = { titleOf(it.second) },
        coverOf = { coverOf(it.second) },
    ).map { entry ->
        when (entry) {
            is ClassicGroupedEntry.DateHeader -> entry
            is ClassicGroupedEntry.SeriesGroup -> entry
            is ClassicGroupedEntry.SingleItem -> ClassicGroupedEntry.SingleItem(entry.item.second)
        }
    }
}

internal fun <T> buildClassicGroupedUpdateEntries(
    items: List<T>,
    groupBySeries: Boolean,
    expandedKeys: Map<String, Boolean>,
    dateOf: (T) -> LocalDate,
    entryIdOf: (T) -> Long,
    titleOf: (T) -> String,
    coverOf: (T) -> EntryCover,
): List<ClassicGroupedEntry<T>> {
    val result = mutableListOf<ClassicGroupedEntry<T>>()
    val byDate = LinkedHashMap<LocalDate, MutableList<T>>()
    items.forEach { item ->
        byDate.getOrPut(dateOf(item)) { mutableListOf() }.add(item)
    }
    byDate.forEach { (date, dayItems) ->
        result += ClassicGroupedEntry.DateHeader(date)
        if (!groupBySeries) {
            dayItems.forEach { result += ClassicGroupedEntry.SingleItem(it) }
            return@forEach
        }
        val bySeries = LinkedHashMap<Long, MutableList<T>>()
        dayItems.forEach { item ->
            bySeries.getOrPut(entryIdOf(item)) { mutableListOf() }.add(item)
        }
        bySeries.forEach { (entryId, seriesItems) ->
            if (seriesItems.size <= 1) {
                seriesItems.forEach { result += ClassicGroupedEntry.SingleItem(it) }
            } else {
                val first = seriesItems.first()
                val key = "${date}_$entryId"
                result += ClassicGroupedEntry.SeriesGroup(
                    key = key,
                    title = titleOf(first),
                    coverData = coverOf(first),
                    count = seriesItems.size,
                )
                if (expandedKeys[key] == true) {
                    seriesItems.forEach { result += ClassicGroupedEntry.SingleItem(it) }
                }
            }
        }
    }
    return result
}

@Composable
internal fun ClassicUpdatesGroupRow(
    title: String,
    count: Int,
    coverData: EntryCover,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle),
        tonalElevation = 1.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ItemCover.Square(
                data = coverData,
                modifier = Modifier.height(44.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(AYMR.strings.updates_group_count, count),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = if (expanded) {
                    Icons.Filled.KeyboardArrowDown
                } else {
                    Icons.AutoMirrored.Filled.KeyboardArrowRight
                },
                contentDescription = null,
            )
        }
    }
}
