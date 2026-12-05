package eu.kanade.tachiyomi.ui.updates.novel

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FlipToBack
import androidx.compose.material.icons.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.TabContent
import eu.kanade.presentation.updates.novel.NovelUpdatesScreen
import eu.kanade.presentation.updates.queue.ToBeUpdatedScreen
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import eu.kanade.tachiyomi.ui.entries.novel.NovelScreen
import eu.kanade.tachiyomi.ui.home.HomeScreen
import eu.kanade.tachiyomi.ui.reader.novel.NovelReaderScreen
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR

@Composable
fun Screen.novelUpdatesTab(
    context: Context,
    fromMore: Boolean,
): TabContent {
    val navigator = LocalNavigator.currentOrThrow
    val screenModel = rememberScreenModel { NovelUpdatesScreenModel() }
    val state by screenModel.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    // Mini-fix: surface "update started / already running" like the manga/anime updates tabs.
    LaunchedEffect(Unit) {
        screenModel.events.collectLatest { event ->
            when (event) {
                is NovelUpdatesScreenModel.Event.LibraryUpdateTriggered -> {
                    val msg = if (event.started) {
                        MR.strings.updating_library
                    } else {
                        MR.strings.update_already_running
                    }
                    context.toast(context.stringResource(msg))
                }
            }
        }
    }

    val navigateUp: (() -> Unit)? = if (fromMore) {
        {
            if (navigator.lastItem == HomeScreen) {
                scope.launch { HomeScreen.openTab(HomeScreen.Tab.NovelLib()) }
            } else {
                navigator.pop()
            }
        }
    } else {
        null
    }

    return TabContent(
        titleRes = AYMR.strings.label_novel,
        searchEnabled = false,
        content = { contentPadding, _ ->
            NovelUpdatesScreen(
                state = state,
                lastUpdated = screenModel.lastUpdated,
                contentPadding = contentPadding,
                onNovelClick = { novelId -> navigator.push(NovelScreen(novelId)) },
                onChapterClick = { chapterId -> navigator.push(NovelReaderScreen(chapterId)) },
                onToggleSelection = screenModel::toggleSelection,
                onMultiBookmarkClicked = screenModel::bookmarkUpdates,
                onMultiMarkAsReadClicked = screenModel::markUpdatesRead,
            )
        },
        actions = if (state.selected.isNotEmpty()) {
            persistentListOf(
                AppBar.Action(
                    title = context.stringResource(MR.strings.action_select_all),
                    icon = Icons.Outlined.SelectAll,
                    onClick = { screenModel.toggleAllSelection(true) },
                ),
                AppBar.Action(
                    title = context.stringResource(MR.strings.action_select_inverse),
                    icon = Icons.Outlined.FlipToBack,
                    onClick = { screenModel.invertSelection() },
                ),
            )
        } else {
            val libraryPreferences = remember { Injekt.get<LibraryPreferences>() }
            val groupUpdates by libraryPreferences.groupUpdatesBySeries().collectAsState()
            persistentListOf(
                AppBar.Action(
                    title = context.stringResource(AYMR.strings.action_toggle_group_updates),
                    icon = Icons.Outlined.ViewAgenda,
                    onClick = { libraryPreferences.groupUpdatesBySeries().set(!groupUpdates) },
                ),
                AppBar.Action(
                    title = context.stringResource(AYMR.strings.action_view_update_queue),
                    icon = Icons.Outlined.PlaylistPlay,
                    onClick = { navigator.push(ToBeUpdatedScreen) },
                ),
                AppBar.Action(
                    title = context.stringResource(MR.strings.action_update_library),
                    icon = Icons.Outlined.Refresh,
                    onClick = { screenModel.updateLibrary() },
                ),
            )
        },
        navigateUp = navigateUp,
    )
}
