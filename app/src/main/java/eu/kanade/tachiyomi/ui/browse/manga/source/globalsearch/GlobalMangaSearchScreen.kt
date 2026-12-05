package eu.kanade.tachiyomi.ui.browse.manga.source.globalsearch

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
import eu.kanade.core.util.ifMangaSourcesLoaded
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.presentation.browse.BrowseBulkActionBar
import eu.kanade.presentation.browse.LocalBrowseSelectedUrls
import eu.kanade.presentation.browse.isSecretHallQuery
import kotlinx.coroutines.launch
import eu.kanade.domain.entries.manga.interactor.UpdateManga
import eu.kanade.presentation.browse.manga.GlobalMangaSearchScreen
import eu.kanade.presentation.browse.openSecretHallIfNeeded
import eu.kanade.presentation.components.MeltdownInitiationHost
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.browse.manga.source.browse.BrowseMangaSourceScreen
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreen
import tachiyomi.presentation.core.screens.LoadingScreen
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class GlobalMangaSearchScreen(
    val searchQuery: String = "",
    private val extensionFilter: String? = null,
) : Screen() {

    @Composable
    override fun Content() {
        if (!ifMangaSourcesLoaded()) {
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
            GlobalMangaSearchScreenModel(
                initialQuery = searchQuery,
                initialExtensionFilter = extensionFilter,
            )
        }
        val state by screenModel.state.collectAsStateWithLifecycle()
        var showSingleLoadingScreen by remember {
            mutableStateOf(
                searchQuery.isNotEmpty() && !extensionFilter.isNullOrEmpty() && state.total == 1,
            )
        }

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
            if (showSingleLoadingScreen) {
                LoadingScreen()

                LaunchedEffect(state.items) {
                    when (val result = state.items.values.singleOrNull()) {
                        MangaSearchItemResult.Loading -> return@LaunchedEffect
                        is MangaSearchItemResult.Success -> {
                            val manga = result.result.singleOrNull()
                            if (manga != null) {
                                navigator.replace(MangaScreen(manga.id, true))
                            } else {
                                // Backoff to result screen
                                showSingleLoadingScreen = false
                            }
                        }
                        else -> showSingleLoadingScreen = false
                    }
                }
            } else {
                val bulkScope = rememberCoroutineScope()
                val selectedMangas = remember { mutableStateMapOf<String, tachiyomi.domain.entries.manga.model.Manga>() }
                val selectionActive = selectedMangas.isNotEmpty()
                val updateManga = remember { Injekt.get<UpdateManga>() }
                androidx.compose.foundation.layout.Box(modifier = androidx.compose.ui.Modifier.fillMaxSize()) {
                    CompositionLocalProvider(LocalBrowseSelectedUrls provides selectedMangas.keys.toSet()) {
                        GlobalMangaSearchScreen(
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
                            getManga = { screenModel.getManga(it) },
                            onChangeSearchFilter = screenModel::setSourceFilter,
                            onChangeLanguageFilter = screenModel::setLanguageFilter,
                            onToggleResults = screenModel::toggleFilterResults,
                            onClickSource = {
                                navigator.push(BrowseMangaSourceScreen(it.id, state.searchQuery))
                            },
                            onClickItem = { manga ->
                                if (selectionActive) {
                                    if (selectedMangas.containsKey(manga.url)) {
                                        selectedMangas.remove(manga.url)
                                    } else {
                                        selectedMangas[manga.url] = manga
                                    }
                                } else {
                                    navigator.push(MangaScreen(manga.id, true))
                                }
                            },
                            onLongClickItem = { manga ->
                                if (selectedMangas.containsKey(manga.url)) {
                                    selectedMangas.remove(manga.url)
                                } else {
                                    selectedMangas[manga.url] = manga
                                }
                            },
                        )
                    }
                    BrowseBulkActionBar(
                        visible = selectionActive,
                        selectedCount = selectedMangas.size,
                        onFavoriteAll = {
                            val targets = selectedMangas.values.toList()
                            selectedMangas.clear()
                            bulkScope.launch {
                                val now = java.time.Instant.now().toEpochMilli()
                                targets.filterNot { it.favorite }.forEach { manga ->
                                    updateManga.await(
                                        tachiyomi.domain.entries.manga.model.MangaUpdate(
                                            id = manga.id,
                                            favorite = true,
                                            dateAdded = now,
                                        ),
                                    )
                                }
                            }
                        },
                        onClear = { selectedMangas.clear() },
                        modifier = androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.BottomCenter),
                    )
                }
            }
        }
    }
}
