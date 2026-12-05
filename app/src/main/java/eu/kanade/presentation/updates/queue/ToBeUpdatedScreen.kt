package eu.kanade.presentation.updates.queue

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.entries.components.ItemCover
import eu.kanade.presentation.util.relativeTimeSpanString
import eu.kanade.tachiyomi.ui.entries.anime.AnimeScreen
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreen
import eu.kanade.tachiyomi.ui.entries.novel.NovelScreen
import eu.kanade.tachiyomi.ui.updates.queue.ToBeUpdatedScreenModel
import eu.kanade.tachiyomi.ui.updates.queue.UpdateQueueItem
import eu.kanade.tachiyomi.ui.updates.queue.UpdateQueueMedia
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.collections.immutable.persistentListOf
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.components.ListGroupHeader
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.LoadingScreen

data object ToBeUpdatedScreen : Screen {
    @Composable
    override fun Content() {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel { ToBeUpdatedScreenModel() }
        val state by screenModel.state.collectAsStateWithLifecycle()

        val queued = state.queuedByMedia[state.selectedMedia].orEmpty()
        val skipped = state.skippedByMedia[state.selectedMedia].orEmpty()

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(AYMR.strings.update_queue_title),
                    navigateUp = navigator::pop,
                    actions = {
                        AppBarActions(
                            persistentListOf(
                                AppBar.Action(
                                    title = stringResource(MR.strings.action_update_library),
                                    icon = Icons.Outlined.Refresh,
                                    onClick = screenModel::refresh,
                                ),
                            ),
                        )
                    },
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { contentPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = state.selectedMedia == UpdateQueueMedia.MANGA,
                        onClick = { screenModel.selectMedia(UpdateQueueMedia.MANGA) },
                        label = { Text(stringResource(MR.strings.manga)) },
                    )
                    FilterChip(
                        selected = state.selectedMedia == UpdateQueueMedia.ANIME,
                        onClick = { screenModel.selectMedia(UpdateQueueMedia.ANIME) },
                        label = { Text(stringResource(AYMR.strings.label_anime)) },
                    )
                    FilterChip(
                        selected = state.selectedMedia == UpdateQueueMedia.NOVEL,
                        onClick = { screenModel.selectMedia(UpdateQueueMedia.NOVEL) },
                        label = { Text(stringResource(AYMR.strings.label_novel)) },
                    )
                }

                when {
                    state.isLoading -> LoadingScreen(Modifier.fillMaxSize())
                    queued.isEmpty() && skipped.isEmpty() -> EmptyScreen(
                        stringRes = AYMR.strings.update_queue_empty,
                        modifier = Modifier.fillMaxSize(),
                    )
                    else -> {
                        val openEntry: (UpdateQueueItem) -> Unit = { item ->
                            when (item.media) {
                                UpdateQueueMedia.MANGA -> navigator.push(MangaScreen(item.id))
                                UpdateQueueMedia.ANIME -> navigator.push(AnimeScreen(item.id))
                                UpdateQueueMedia.NOVEL -> navigator.push(NovelScreen(item.id))
                            }
                        }
                        val forceUpdate: (UpdateQueueItem) -> Unit = { item ->
                            screenModel.forceUpdateEntry(context, item)
                            context.toast(MR.strings.updating_library)
                        }

                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 16.dp),
                        ) {
                            if (queued.isNotEmpty()) {
                                item(key = "queued_header") {
                                    ListGroupHeader(
                                        text = stringResource(AYMR.strings.update_queue_queued_header, queued.size),
                                    )
                                }
                                items(
                                    items = queued,
                                    key = { "q-${it.media}-${it.id}" },
                                ) { item ->
                                    UpdateQueueRow(
                                        item = item,
                                        subtitle = buildString {
                                            append(item.sourceName)
                                            if (item.nextUpdateMillis > 0L) {
                                                append(" • ")
                                                append(relativeTimeSpanString(item.nextUpdateMillis))
                                            }
                                        },
                                        onClick = { openEntry(item) },
                                        onForceUpdate = { forceUpdate(item) },
                                    )
                                }
                            }

                            if (skipped.isNotEmpty()) {
                                item(key = "skipped_header") {
                                    ListGroupHeader(
                                        text = stringResource(AYMR.strings.update_queue_skipped_header, skipped.size),
                                    )
                                }
                                items(
                                    items = skipped,
                                    key = { "s-${it.media}-${it.id}" },
                                ) { item ->
                                    UpdateQueueRow(
                                        item = item,
                                        subtitle = "${item.sourceName} • ${item.skipReason.orEmpty()}",
                                        onClick = { openEntry(item) },
                                        onForceUpdate = { forceUpdate(item) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateQueueRow(
    item: UpdateQueueItem,
    subtitle: String,
    onClick: () -> Unit,
    onForceUpdate: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ItemCover.Book(
            data = item.coverData,
            modifier = Modifier.height(52.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (item.skipReason != null) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onForceUpdate) {
            Icon(
                imageVector = Icons.Outlined.PlayArrow,
                contentDescription = stringResource(AYMR.strings.update_queue_force_update),
            )
        }
    }
}
