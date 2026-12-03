package eu.kanade.tachiyomi.ui.browse.novel.source.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.browse.components.SourceFilterSearchField
import eu.kanade.presentation.browse.components.matchesSourceFilterQuery
import eu.kanade.presentation.components.AdaptiveSheet
import eu.kanade.tachiyomi.novelsource.model.NovelFilter
import eu.kanade.tachiyomi.novelsource.model.NovelFilterList
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import tachiyomi.core.common.preference.TriState
import tachiyomi.domain.source.model.SavedSearch
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.components.CheckboxItem
import tachiyomi.presentation.core.components.CollapsibleBox
import tachiyomi.presentation.core.components.HeadingItem
import tachiyomi.presentation.core.components.SelectItem
import tachiyomi.presentation.core.components.SortItem
import tachiyomi.presentation.core.components.TextItem
import tachiyomi.presentation.core.components.TriStateItem
import tachiyomi.presentation.core.components.material.Button
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun SourceFilterNovelDialog(
    onDismissRequest: () -> Unit,
    filters: NovelFilterList,
    onReset: () -> Unit,
    onFilter: () -> Unit,
    onUpdate: (NovelFilterList) -> Unit,
    savedSearches: ImmutableList<Pair<SavedSearch, Boolean>> = persistentListOf(),
    onSaveSearch: () -> Unit = {},
    onOpenSavedSearch: (SavedSearch) -> Unit = {},
    onDeleteSavedSearch: (SavedSearch) -> Unit = {},
) {
    val updateFilters = { onUpdate(filters) }
    var filterQuery by rememberSaveable { mutableStateOf("") }

    AdaptiveSheet(onDismissRequest = onDismissRequest) {
        LazyColumn {
            stickyHeader {
                Column(modifier = Modifier.background(MaterialTheme.colorScheme.background)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp),
                    ) {
                        TextButton(onClick = onReset) {
                            Text(
                                text = stringResource(MR.strings.action_reset),
                                style = LocalTextStyle.current.copy(
                                    color = MaterialTheme.colorScheme.primary,
                                ),
                            )
                        }

                        TextButton(onClick = onSaveSearch) {
                            Icon(
                                imageVector = Icons.Outlined.Save,
                                contentDescription = stringResource(AYMR.strings.save_search),
                            )
                        }

                        Spacer(modifier = Modifier.weight(1f))

                        Button(onClick = {
                            onFilter()
                            onDismissRequest()
                        }) {
                            Text(stringResource(MR.strings.action_filter))
                        }
                    }
                    SourceFilterSearchField(
                        query = filterQuery,
                        onQueryChange = { filterQuery = it },
                    )
                    HorizontalDivider()
                }
            }

            items(filters) {
                FilterItem(filter = it, query = filterQuery, onUpdate = updateFilters)
            }

            if (savedSearches.isNotEmpty()) {
                item {
                    HorizontalDivider()
                    Text(
                        text = stringResource(AYMR.strings.saved_search),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                items(savedSearches) { (search, isActive) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenSavedSearch(search) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = search.name,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (isActive) MaterialTheme.colorScheme.primary else LocalTextStyle.current.color,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { onDeleteSavedSearch(search) }) {
                            Icon(
                                imageVector = Icons.Outlined.Delete,
                                contentDescription = stringResource(MR.strings.action_delete),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterItem(
    filter: NovelFilter<*>,
    query: String = "",
    onUpdate: () -> Unit,
) {
    val hasQuery = query.isNotBlank()
    when (filter) {
        is NovelFilter.Header -> {
            if (!hasQuery) HeadingItem(filter.name)
        }
        is NovelFilter.Separator -> {
            if (!hasQuery) HorizontalDivider()
        }
        is NovelFilter.CheckBox -> {
            if (hasQuery && !matchesSourceFilterQuery(filter.name, query)) return
            CheckboxItem(
                label = filter.name,
                checked = filter.state,
            ) {
                filter.state = !filter.state
                onUpdate()
            }
        }
        is NovelFilter.Switch -> {
            if (hasQuery && !matchesSourceFilterQuery(filter.name, query)) return
            CheckboxItem(
                label = filter.name,
                checked = filter.state,
            ) {
                filter.state = !filter.state
                onUpdate()
            }
        }
        is NovelFilter.TriState -> {
            if (hasQuery && !matchesSourceFilterQuery(filter.name, query)) return
            TriStateItem(
                label = filter.name,
                state = filter.state.toTriStateFilter(),
            ) {
                filter.state = filter.state.toTriStateFilter().next().toTriStateInt()
                onUpdate()
            }
        }
        is NovelFilter.Text -> {
            if (hasQuery && !matchesSourceFilterQuery(filter.name, query)) return
            TextItem(
                label = filter.name,
                value = filter.state,
            ) {
                filter.state = it
                onUpdate()
            }
        }
        is NovelFilter.Select<*> -> {
            if (
                hasQuery &&
                !matchesSourceFilterQuery(filter.name, query) &&
                filter.values.none { matchesSourceFilterQuery(it.toString(), query) }
            ) {
                return
            }
            SelectItem(
                label = filter.name,
                options = filter.values,
                selectedIndex = filter.state,
                onSelect = {
                    filter.state = it
                    onUpdate()
                },
            )
        }
        is NovelFilter.Sort -> {
            val headingMatches = matchesSourceFilterQuery(filter.name, query)
            val matchingIndices = filter.values.mapIndexedNotNull { index, item ->
                if (!hasQuery || headingMatches || matchesSourceFilterQuery(item, query)) index else null
            }
            if (hasQuery && matchingIndices.isEmpty()) return
            CollapsibleBox(
                heading = filter.name,
                forceExpanded = true.takeIf { hasQuery },
            ) {
                Column {
                    matchingIndices.forEach { index ->
                        val item = filter.values[index]
                        SortItem(
                            label = item,
                            sortDescending = filter.state?.ascending?.not()
                                ?.takeIf { index == filter.state?.index },
                        ) {
                            val ascending = if (index == filter.state?.index) {
                                !(filter.state?.ascending ?: true)
                            } else {
                                // BRN-17: `filter.state!!` NPE-crashed the first click when the
                                // source declared Sort without an initial Selection (API default
                                // null); first click now sorts ascending (upstream null-safe).
                                filter.state?.ascending ?: true
                            }
                            filter.state = NovelFilter.Sort.Selection(
                                index = index,
                                ascending = ascending,
                            )
                            onUpdate()
                        }
                    }
                }
            }
        }
        is NovelFilter.Group<*> -> {
            val headingMatches = matchesSourceFilterQuery(filter.name, query)
            val children = filter.state.filterIsInstance<NovelFilter<*>>()
            val visibleChildren = if (!hasQuery || headingMatches) {
                children
            } else {
                children.filter { it.matchesFilterSearch(query) }
            }
            if (hasQuery && !headingMatches && visibleChildren.isEmpty()) return
            val childQuery = if (headingMatches) "" else query
            CollapsibleBox(
                heading = filter.name,
                forceExpanded = true.takeIf { hasQuery },
            ) {
                Column {
                    visibleChildren.forEach {
                        FilterItem(filter = it, query = childQuery, onUpdate = onUpdate)
                    }
                }
            }
        }
    }
}

private fun NovelFilter<*>.matchesFilterSearch(query: String): Boolean {
    if (query.isBlank()) return true
    return when (this) {
        is NovelFilter.Header, is NovelFilter.Separator -> false
        is NovelFilter.Select<*> -> matchesSourceFilterQuery(name, query) ||
            values.any { matchesSourceFilterQuery(it.toString(), query) }
        is NovelFilter.Sort -> matchesSourceFilterQuery(name, query) ||
            values.any { matchesSourceFilterQuery(it, query) }
        is NovelFilter.Group<*> -> matchesSourceFilterQuery(name, query) ||
            state.filterIsInstance<NovelFilter<*>>().any { it.matchesFilterSearch(query) }
        else -> matchesSourceFilterQuery(name, query)
    }
}

private fun Int.toTriStateFilter(): TriState {
    return when (this) {
        NovelFilter.TriState.STATE_IGNORE -> TriState.DISABLED
        NovelFilter.TriState.STATE_INCLUDE -> TriState.ENABLED_IS
        NovelFilter.TriState.STATE_EXCLUDE -> TriState.ENABLED_NOT
        else -> throw IllegalStateException("Unknown TriState state: $this")
    }
}

private fun TriState.toTriStateInt(): Int {
    return when (this) {
        TriState.DISABLED -> NovelFilter.TriState.STATE_IGNORE
        TriState.ENABLED_IS -> NovelFilter.TriState.STATE_INCLUDE
        TriState.ENABLED_NOT -> NovelFilter.TriState.STATE_EXCLUDE
    }
}
