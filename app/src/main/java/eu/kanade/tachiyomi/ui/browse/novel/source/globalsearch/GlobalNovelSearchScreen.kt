package eu.kanade.tachiyomi.ui.browse.novel.source.globalsearch

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.core.util.ifNovelSourcesLoaded
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.presentation.browse.BrowseBulkActionBar
import eu.kanade.presentation.browse.LocalBrowseSelectedUrls
import eu.kanade.presentation.browse.isSecretHallQuery
import kotlinx.coroutines.launch
import eu.kanade.presentation.browse.novel.GlobalNovelSearchScreen
import eu.kanade.presentation.browse.openSecretHallIfNeeded
import eu.kanade.presentation.components.MeltdownInitiationHost
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.browse.novel.source.browse.BrowseNovelSourceScreen
import eu.kanade.tachiyomi.ui.entries.novel.NovelScreen
import tachiyomi.presentation.core.screens.LoadingScreen
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class GlobalNovelSearchScreen(
    val searchQuery: String = "",
) : Screen() {

    @Composable
    override fun Content() {
        if (!ifNovelSourcesLoaded()) {
            LoadingScreen()
            return
        }

        val navigator = LocalNavigator.currentOrThrow
        if (isSecretHallQuery(searchQuery)) {
            LaunchedEffect(searchQuery) {
                openSecretHallIfNeeded(navigator, searchQuery)
            }
            LoadingScreen()
            return
        }
        val screenModel = rememberScreenModel {
            GlobalNovelSearchScreenModel(
                initialQuery = searchQuery,
            )
        }
        val state by screenModel.state.collectAsStateWithLifecycle()

        // Шаг 1 пасхалки: триггер "third impact" / "третий удар".
        val uiPreferences = remember { Injekt.get<UiPreferences>() }
        var meltdownTriggered by remember { mutableStateOf(false) }

        MeltdownInitiationHost(
            triggered = meltdownTriggered,
            onAcknowledged = {
                meltdownTriggered = false
                uiPreferences.meltdownStage().set(1)
            },
            onDismiss = {
                meltdownTriggered = false
            },
        ) {
            val bulkScope = rememberCoroutineScope()
            val selectedNovels = remember { mutableStateMapOf<String, tachiyomi.domain.entries.novel.model.Novel>() }
            val selectionActive = selectedNovels.isNotEmpty()
            val updateNovel = remember { Injekt.get<eu.kanade.domain.entries.novel.interactor.UpdateNovel>() }
            androidx.compose.foundation.layout.Box(modifier = androidx.compose.ui.Modifier.fillMaxSize()) {
                CompositionLocalProvider(LocalBrowseSelectedUrls provides selectedNovels.keys.toSet()) {
                    GlobalNovelSearchScreen(
                        state = state,
                        navigateUp = navigator::pop,
                        onChangeSearchQuery = screenModel::updateSearchQuery,
                        onSearch = { enteredQuery ->
                            val trimmed = enteredQuery.trim().lowercase()
                            if (trimmed == "third impact" || trimmed == "третий удар") {
                                meltdownTriggered = true
                            }
                            if (!openSecretHallIfNeeded(navigator, enteredQuery)) {
                                screenModel.search()
                            }
                        },
                        onChangeSearchFilter = screenModel::setSourceFilter,
                        onChangeLanguageFilter = screenModel::setLanguageFilter,
                        onToggleResults = screenModel::toggleFilterResults,
                        getNovel = { screenModel.getNovel(it) },
                        onClickSource = {
                            navigator.push(BrowseNovelSourceScreen(it.id, state.searchQuery))
                        },
                        onClickItem = { novel ->
                            if (selectionActive) {
                                if (selectedNovels.containsKey(novel.url)) {
                                    selectedNovels.remove(novel.url)
                                } else {
                                    selectedNovels[novel.url] = novel
                                }
                            } else {
                                navigator.push(NovelScreen(novel.id, true))
                            }
                        },
                        onLongClickItem = { novel ->
                            if (selectedNovels.containsKey(novel.url)) {
                                selectedNovels.remove(novel.url)
                            } else {
                                selectedNovels[novel.url] = novel
                            }
                        },
                    )
                }
                BrowseBulkActionBar(
                    visible = selectionActive,
                    selectedCount = selectedNovels.size,
                    onFavoriteAll = {
                        val targets = selectedNovels.values.toList()
                        selectedNovels.clear()
                        bulkScope.launch {
                            val now = java.time.Instant.now().toEpochMilli()
                            targets.filterNot { it.favorite }.forEach { novel ->
                                updateNovel.await(
                                    tachiyomi.domain.entries.novel.model.NovelUpdate(
                                        id = novel.id,
                                        favorite = true,
                                        dateAdded = now,
                                    ),
                                )
                            }
                        }
                    },
                    onClear = { selectedNovels.clear() },
                    modifier = androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.BottomCenter),
                )
            }
        }
    }
}
