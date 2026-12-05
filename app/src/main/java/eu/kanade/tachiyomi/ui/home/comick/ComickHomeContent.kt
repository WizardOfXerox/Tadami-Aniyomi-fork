package eu.kanade.tachiyomi.ui.home.comick

import android.text.format.DateUtils
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import coil3.compose.AsyncImage
import eu.kanade.presentation.components.AuroraBackground
import eu.kanade.presentation.components.LocalHostScaffoldContentPadding
import eu.kanade.presentation.easteregg.crystal.CrystalSilkBackdrop
import eu.kanade.presentation.theme.AuroraTheme
import eu.kanade.presentation.util.formatChapterNumber
import eu.kanade.tachiyomi.ui.browse.BrowseTab
import eu.kanade.tachiyomi.ui.browse.anime.source.globalsearch.GlobalAnimeSearchScreen
import eu.kanade.tachiyomi.ui.browse.manga.source.globalsearch.GlobalMangaSearchScreen
import eu.kanade.tachiyomi.ui.browse.novel.source.globalsearch.GlobalNovelSearchScreen
import eu.kanade.tachiyomi.ui.discovery.DiscoveryFeedScreen
import eu.kanade.tachiyomi.ui.entries.anime.AnimeScreen
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreen
import eu.kanade.tachiyomi.ui.entries.novel.NovelScreen
import eu.kanade.tachiyomi.ui.entries.suggestions.toDirectEntryScreenOrNull
import eu.kanade.tachiyomi.ui.entries.suggestions.toGlobalSearchScreen
import eu.kanade.tachiyomi.ui.history.HistoriesTab
import eu.kanade.tachiyomi.ui.home.HomeHubDiscoveryItem
import eu.kanade.tachiyomi.ui.home.HomeHubHistory
import eu.kanade.tachiyomi.ui.home.HomeHubSection
import eu.kanade.tachiyomi.ui.home.HomeHubUiState
import eu.kanade.tachiyomi.ui.home.toSuggestionItem
import eu.kanade.tachiyomi.ui.updates.UpdatesTab
import kotlinx.coroutines.launch
import tachiyomi.domain.discovery.model.DiscoveryMediaType
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.LocalAppHaptics

@Immutable
private data class ComickFeaturedItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val coverData: Any?,
    val genres: List<String>,
    val section: HomeHubSection,
    val entryId: Long? = null,
    val discoveryItem: HomeHubDiscoveryItem? = null,
)

@Immutable
private data class ComickPopularItem(
    val id: String,
    val rank: Int,
    val title: String,
    val subtitle: String?,
    val coverData: Any?,
    val section: HomeHubSection,
    val entryId: Long? = null,
    val discoveryItem: HomeHubDiscoveryItem? = null,
)

@Composable
internal fun ComickHomeContent(
    animeState: HomeHubUiState,
    mangaState: HomeHubUiState,
    novelState: HomeHubUiState,
    updatesState: ComickUpdatesState,
    showAnime: Boolean,
    showManga: Boolean,
    showNovel: Boolean,
    onResumeAnimeHero: () -> Unit,
    onResumeMangaHero: () -> Unit,
    onResumeNovelHero: () -> Unit,
    onRefreshDiscovery: (ComickMediaFilter) -> Unit,
    extraHeaderStrip: (@Composable () -> Unit)? = null,
) {
    val colors = AuroraTheme.colors
    val navigator = LocalNavigator.currentOrThrow
    val tabNavigator = LocalTabNavigator.current
    val appHaptics = LocalAppHaptics.current
    val scope = rememberCoroutineScope()

    val scaffoldBottomPadding = LocalHostScaffoldContentPadding.current?.calculateBottomPadding() ?: 0.dp
    val availableFilters = remember(showAnime, showManga, showNovel) {
        buildList {
            val enabledCount = listOf(showAnime, showManga, showNovel).count { it }
            if (enabledCount > 1) add(ComickMediaFilter.ALL)
            if (showAnime) add(ComickMediaFilter.ANIME)
            if (showManga) add(ComickMediaFilter.MANGA)
            if (showNovel) add(ComickMediaFilter.NOVEL)
        }.ifEmpty { listOf(ComickMediaFilter.ANIME) }
    }

    var selectedFilter by rememberSaveable { mutableStateOf(availableFilters.first()) }
    if (selectedFilter !in availableFilters) {
        selectedFilter = availableFilters.first()
    }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val normalizedQuery = searchQuery.trim().lowercase()

    val includeAnime = showAnime &&
        (selectedFilter == ComickMediaFilter.ALL || selectedFilter == ComickMediaFilter.ANIME)
    val includeManga = showManga &&
        (selectedFilter == ComickMediaFilter.ALL || selectedFilter == ComickMediaFilter.MANGA)
    val includeNovel = showNovel &&
        (selectedFilter == ComickMediaFilter.ALL || selectedFilter == ComickMediaFilter.NOVEL)

    val featuredItems = remember(animeState, mangaState, novelState, includeAnime, includeManga, includeNovel, normalizedQuery) {
        buildList {
            if (includeAnime) {
                animeState.hero?.let { hero ->
                    add(
                        ComickFeaturedItem(
                            id = "anime_hero_${hero.entryId}",
                            title = hero.title,
                            subtitle = "Continue Ep. ${formatChapterNumber(hero.progressNumber)}",
                            coverData = hero.coverData,
                            genres = listOf("Continue Watching"),
                            section = HomeHubSection.Anime,
                            entryId = hero.entryId,
                        ),
                    )
                }
                val animePool = (animeState.discoveryPool.ifEmpty { animeState.discovery }).take(4)
                animePool.forEach { item ->
                    add(
                        ComickFeaturedItem(
                            id = "anime_disc_${item.cleanTitle}",
                            title = item.title,
                            subtitle = item.seedTitle?.let { "Because you watched $it" } ?: "Trending Anime",
                            coverData = item.coverUrl,
                            genres = item.genres.take(3),
                            section = HomeHubSection.Anime,
                            discoveryItem = item,
                        ),
                    )
                }
            }
            if (includeManga) {
                mangaState.hero?.let { hero ->
                    add(
                        ComickFeaturedItem(
                            id = "manga_hero_${hero.entryId}",
                            title = hero.title,
                            subtitle = "Continue Ch. ${formatChapterNumber(hero.progressNumber)}",
                            coverData = hero.coverData,
                            genres = listOf("Continue Reading"),
                            section = HomeHubSection.Manga,
                            entryId = hero.entryId,
                        ),
                    )
                }
                val mangaPool = (mangaState.discoveryPool.ifEmpty { mangaState.discovery }).take(4)
                mangaPool.forEach { item ->
                    add(
                        ComickFeaturedItem(
                            id = "manga_disc_${item.cleanTitle}",
                            title = item.title,
                            subtitle = item.seedTitle?.let { "Because you read $it" } ?: "Trending Manga",
                            coverData = item.coverUrl,
                            genres = item.genres.take(3),
                            section = HomeHubSection.Manga,
                            discoveryItem = item,
                        ),
                    )
                }
            }
            if (includeNovel) {
                novelState.hero?.let { hero ->
                    add(
                        ComickFeaturedItem(
                            id = "novel_hero_${hero.entryId}",
                            title = hero.title,
                            subtitle = "Continue Ch. ${formatChapterNumber(hero.progressNumber)}",
                            coverData = hero.coverData,
                            genres = listOf("Continue Reading"),
                            section = HomeHubSection.Novel,
                            entryId = hero.entryId,
                        ),
                    )
                }
                val novelPool = (novelState.discoveryPool.ifEmpty { novelState.discovery }).take(4)
                novelPool.forEach { item ->
                    add(
                        ComickFeaturedItem(
                            id = "novel_disc_${item.cleanTitle}",
                            title = item.title,
                            subtitle = item.seedTitle?.let { "Because you read $it" } ?: "Trending Novel",
                            coverData = item.coverUrl,
                            genres = item.genres.take(3),
                            section = HomeHubSection.Novel,
                            discoveryItem = item,
                        ),
                    )
                }
            }
        }
            .distinctBy { it.section to it.title.lowercase() }
            .filter { normalizedQuery.isEmpty() || it.title.lowercase().contains(normalizedQuery) }
            .take(10)
    }

    val continueItems = remember(
        animeState.history,
        mangaState.history,
        novelState.history,
        includeAnime,
        includeManga,
        includeNovel,
        normalizedQuery,
    ) {
        buildList {
            if (includeAnime) addAll(animeState.history)
            if (includeManga) addAll(mangaState.history)
            if (includeNovel) addAll(novelState.history)
        }
            .filter { normalizedQuery.isEmpty() || it.title.lowercase().contains(normalizedQuery) }
            .take(18)
    }

    val latestUpdates = remember(updatesState.items, includeAnime, includeManga, includeNovel, normalizedQuery) {
        updatesState.items
            .filter { item ->
                when (item.section) {
                    HomeHubSection.Anime -> includeAnime
                    HomeHubSection.Manga -> includeManga
                    HomeHubSection.Novel -> includeNovel
                }
            }
            .filter {
                normalizedQuery.isEmpty() ||
                    it.title.lowercase().contains(normalizedQuery) ||
                    it.chapterName.lowercase().contains(normalizedQuery)
            }
            .take(12)
    }

    val popularItems = remember(animeState, mangaState, novelState, includeAnime, includeManga, includeNovel, normalizedQuery) {
        val raw = buildList {
            if (includeAnime) {
                val disc = animeState.discovery.ifEmpty { animeState.discoveryPool }
                disc.forEach { item ->
                    add(
                        ComickPopularItem(
                            id = "pop_a_${item.cleanTitle}",
                            rank = 0,
                            title = item.title,
                            subtitle = item.genres.firstOrNull(),
                            coverData = item.coverUrl,
                            section = HomeHubSection.Anime,
                            discoveryItem = item,
                        ),
                    )
                }
            }
            if (includeManga) {
                val disc = mangaState.discovery.ifEmpty { mangaState.discoveryPool }
                disc.forEach { item ->
                    add(
                        ComickPopularItem(
                            id = "pop_m_${item.cleanTitle}",
                            rank = 0,
                            title = item.title,
                            subtitle = item.genres.firstOrNull(),
                            coverData = item.coverUrl,
                            section = HomeHubSection.Manga,
                            discoveryItem = item,
                        ),
                    )
                }
            }
            if (includeNovel) {
                val disc = novelState.discovery.ifEmpty { novelState.discoveryPool }
                disc.forEach { item ->
                    add(
                        ComickPopularItem(
                            id = "pop_n_${item.cleanTitle}",
                            rank = 0,
                            title = item.title,
                            subtitle = item.genres.firstOrNull(),
                            coverData = item.coverUrl,
                            section = HomeHubSection.Novel,
                            discoveryItem = item,
                        ),
                    )
                }
            }
        }
            .distinctBy { it.section to it.title.lowercase() }
            .filter { normalizedQuery.isEmpty() || it.title.lowercase().contains(normalizedQuery) }
            .take(18)

        raw.mapIndexed { index, item -> item.copy(rank = index + 1) }
    }

    val openEntry: (HomeHubSection, Long) -> Unit = { section, entryId ->
        appHaptics.tap()
        when (section) {
            HomeHubSection.Anime -> navigator.push(AnimeScreen(entryId))
            HomeHubSection.Manga -> navigator.push(MangaScreen(entryId))
            HomeHubSection.Novel -> navigator.push(NovelScreen(entryId))
        }
    }

    val openDiscovery: (HomeHubDiscoveryItem) -> Unit = { item ->
        appHaptics.tap()
        scope.launch {
            val suggestion = item.toSuggestionItem()
            navigator.push(suggestion.toDirectEntryScreenOrNull() ?: suggestion.toGlobalSearchScreen())
        }
    }

    val openGlobalSearch: (String) -> Unit = { query ->
        appHaptics.tap()
        when (selectedFilter) {
            ComickMediaFilter.ANIME -> navigator.push(GlobalAnimeSearchScreen(query))
            ComickMediaFilter.NOVEL -> navigator.push(GlobalNovelSearchScreen(query))
            ComickMediaFilter.ALL, ComickMediaFilter.MANGA -> navigator.push(GlobalMangaSearchScreen(query))
        }
    }

    AuroraBackground(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize()) {
            CrystalSilkBackdrop(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(300.dp)
                    .align(Alignment.TopCenter),
                openCanvas = true,
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = 8.dp,
                    bottom = scaffoldBottomPadding + 104.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                item(key = "comick_header") {
                    ComickTopBar(
                        searchQuery = searchQuery,
                        onSearchQueryChange = { searchQuery = it },
                        onGlobalSearchSubmit = { openGlobalSearch(searchQuery.trim()) },
                        availableFilters = availableFilters,
                        selectedFilter = selectedFilter,
                        onSelectFilter = {
                            appHaptics.tap()
                            selectedFilter = it
                        },
                        onRefreshClick = {
                            appHaptics.tap()
                            onRefreshDiscovery(selectedFilter)
                        },
                        onSwipeClick = {
                            appHaptics.tap()
                            val mediaKey = when (selectedFilter) {
                                ComickMediaFilter.ANIME, ComickMediaFilter.ALL -> DiscoveryMediaType.ANIME.key
                                ComickMediaFilter.MANGA -> DiscoveryMediaType.MANGA.key
                                ComickMediaFilter.NOVEL -> DiscoveryMediaType.NOVEL.key
                            }
                            navigator.push(eu.kanade.tachiyomi.ui.discovery.SwipeDiscoveryScreen(mediaKey))
                        },
                    )
                }

                if (extraHeaderStrip != null) {
                    item(key = "comick_extra_strip") {
                        extraHeaderStrip()
                    }
                }

                if (normalizedQuery.isNotEmpty()) {
                    item(key = "comick_search_cta") {
                        ComickGlobalSearchBanner(
                            query = searchQuery.trim(),
                            selectedFilter = selectedFilter,
                            onClick = { openGlobalSearch(searchQuery.trim()) },
                        )
                    }
                }

                if (featuredItems.isNotEmpty()) {
                    item(key = "comick_featured") {
                        ComickFeaturedCarousel(
                            items = featuredItems,
                            onItemClick = { item ->
                                when {
                                    item.discoveryItem != null -> openDiscovery(item.discoveryItem)
                                    item.entryId != null -> openEntry(item.section, item.entryId)
                                }
                            },
                            onResumeHeroClick = { item ->
                                when {
                                    item.id.startsWith("anime_hero_") -> onResumeAnimeHero()
                                    item.id.startsWith("manga_hero_") -> onResumeMangaHero()
                                    item.id.startsWith("novel_hero_") -> onResumeNovelHero()
                                    item.discoveryItem != null -> openDiscovery(item.discoveryItem)
                                    item.entryId != null -> openEntry(item.section, item.entryId)
                                }
                            },
                        )
                    }
                }

                if (continueItems.isNotEmpty()) {
                    item(key = "comick_continue_reading") {
                        ComickContinueSection(
                            items = continueItems,
                            onItemClick = { openEntry(it.section, it.entryId) },
                            onSeeAllClick = {
                                appHaptics.tap()
                                navigator.push(HistoriesTab)
                            },
                        )
                    }
                }

                if (latestUpdates.isNotEmpty()) {
                    item(key = "comick_latest_updates_header") {
                        ComickSectionHeader(
                            title = stringResource(AYMR.strings.comick_home_latest_updates),
                            actionLabel = stringResource(AYMR.strings.comick_home_see_all),
                            onActionClick = {
                                appHaptics.tap()
                                tabNavigator.current = UpdatesTab
                            },
                        )
                    }
                    item(key = "comick_latest_updates_card") {
                        ComickLatestUpdatesCard(
                            items = latestUpdates,
                            onItemClick = { openEntry(it.section, it.entryId) },
                        )
                    }
                }

                if (popularItems.isNotEmpty()) {
                    item(key = "comick_popular_header") {
                        ComickSectionHeader(
                            title = stringResource(AYMR.strings.comick_home_popular_trending),
                            actionLabel = stringResource(AYMR.strings.comick_home_explore),
                            onActionClick = {
                                appHaptics.tap()
                                val mediaKey = when (selectedFilter) {
                                    ComickMediaFilter.ANIME, ComickMediaFilter.ALL -> DiscoveryMediaType.ANIME.key
                                    ComickMediaFilter.MANGA -> DiscoveryMediaType.MANGA.key
                                    ComickMediaFilter.NOVEL -> DiscoveryMediaType.NOVEL.key
                                }
                                navigator.push(DiscoveryFeedScreen(mediaKey))
                            },
                        )
                    }
                    val rows = popularItems.chunked(3)
                    items(count = rows.size, key = { idx -> "pop_row_$idx" }) { rowIdx ->
                        ComickPopularGridRow(
                            rowItems = rows[rowIdx],
                            onItemClick = { item ->
                                when {
                                    item.discoveryItem != null -> openDiscovery(item.discoveryItem)
                                    item.entryId != null -> openEntry(item.section, item.entryId)
                                }
                            },
                        )
                    }
                }

                if (
                    featuredItems.isEmpty() &&
                    continueItems.isEmpty() &&
                    latestUpdates.isEmpty() &&
                    popularItems.isEmpty()
                ) {
                    item(key = "comick_empty") {
                        ComickEmptyHomeCard(
                            hasSearchQuery = normalizedQuery.isNotEmpty(),
                            onBrowseSources = {
                                appHaptics.tap()
                                tabNavigator.current = BrowseTab
                            },
                            onGlobalSearch = { openGlobalSearch(searchQuery.trim()) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ComickTopBar(
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onGlobalSearchSubmit: () -> Unit,
    availableFilters: List<ComickMediaFilter>,
    selectedFilter: ComickMediaFilter,
    onSelectFilter: (ComickMediaFilter) -> Unit,
    onRefreshClick: () -> Unit,
    onSwipeClick: () -> Unit,
) {
    val colors = AuroraTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(colors.accent),
                )
                Text(
                    text = "Tadami",
                    color = colors.textPrimary,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 22.sp,
                    letterSpacing = (-0.5).sp,
                )
                Text(
                    text = "DISCOVERY",
                    color = colors.accent,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    letterSpacing = 1.2.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(colors.accent.copy(alpha = 0.14f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onSwipeClick,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(colors.cardBackground)
                        .border(1.dp, colors.divider, CircleShape),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Explore,
                        contentDescription = "Swipe pick",
                        tint = colors.accent,
                        modifier = Modifier.size(18.dp),
                    )
                }

                IconButton(
                    onClick = onRefreshClick,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(colors.cardBackground)
                        .border(1.dp, colors.divider, CircleShape),
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh",
                        tint = colors.textPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(colors.cardBackground)
                .border(1.dp, colors.divider, RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(18.dp),
            )
            Box(modifier = Modifier.weight(1f)) {
                if (searchQuery.isEmpty()) {
                    Text(
                        text = stringResource(AYMR.strings.comick_home_search_hint),
                        color = colors.textSecondary.copy(alpha = 0.75f),
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = colors.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onGlobalSearchSubmit() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (searchQuery.isNotEmpty()) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Clear",
                    tint = colors.textSecondary,
                    modifier = Modifier
                        .size(18.dp)
                        .clickable { onSearchQueryChange("") },
                )
            }
        }

        if (availableFilters.size > 1) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                availableFilters.forEach { filter ->
                    val selected = filter == selectedFilter
                    val bgColor by animateColorAsState(
                        targetValue = if (selected) colors.accent else colors.cardBackground,
                        label = "chip_bg",
                    )
                    val textColor by animateColorAsState(
                        targetValue = if (selected) Color.Black else colors.textSecondary,
                        label = "chip_fg",
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(bgColor)
                            .border(1.dp, if (selected) colors.accent else colors.divider, RoundedCornerShape(10.dp))
                            .clickable { onSelectFilter(filter) }
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = filter.label,
                            color = textColor,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ComickGlobalSearchBanner(
    query: String,
    selectedFilter: ComickMediaFilter,
    onClick: () -> Unit,
) {
    val colors = AuroraTheme.colors
    val targetLabel = when (selectedFilter) {
        ComickMediaFilter.ANIME -> "anime sources"
        ComickMediaFilter.NOVEL -> "novel sources"
        ComickMediaFilter.ALL, ComickMediaFilter.MANGA -> "manga sources"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.accent.copy(alpha = 0.14f))
            .border(1.dp, colors.accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "Search \"$query\" across all $targetLabel",
            color = colors.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
            contentDescription = null,
            tint = colors.accent,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun ComickFeaturedCarousel(
    items: List<ComickFeaturedItem>,
    onItemClick: (ComickFeaturedItem) -> Unit,
    onResumeHeroClick: (ComickFeaturedItem) -> Unit,
) {
    val colors = AuroraTheme.colors
    val pagerState = rememberPagerState(pageCount = { items.size })

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            pageSpacing = 12.dp,
            modifier = Modifier.fillMaxWidth(),
        ) { page ->
            val item = items[page]
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(184.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(colors.cardBackground)
                    .border(1.dp, colors.divider, RoundedCornerShape(18.dp))
                    .clickable { onItemClick(item) },
            ) {
                AsyncImage(
                    model = item.coverData,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .blur(20.dp),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.86f),
                                    Color.Black.copy(alpha = 0.62f),
                                ),
                            ),
                        ),
                )

                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AsyncImage(
                        model = item.coverData,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(106.dp)
                            .height(152.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(12.dp)),
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize(),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                MediaTypeBadge(section = item.section)
                                item.genres.take(2).forEach { genre ->
                                    Text(
                                        text = genre,
                                        color = Color.White.copy(alpha = 0.85f),
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Color.White.copy(alpha = 0.12f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            }

                            Text(
                                text = item.title,
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                lineHeight = 20.sp,
                            )

                            Text(
                                text = item.subtitle,
                                color = Color.White.copy(alpha = 0.72f),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.accent)
                                .clickable { onResumeHeroClick(item) }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = Color.Black,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = if (item.id.contains("_hero_")) {
                                    stringResource(AYMR.strings.comick_home_featured_cta_continue)
                                } else {
                                    stringResource(AYMR.strings.comick_home_featured_cta_open)
                                },
                                color = Color.Black,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }

        if (items.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(items.size) { idx ->
                    val selected = pagerState.currentPage == idx
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .height(5.dp)
                            .width(if (selected) 18.dp else 5.dp)
                            .clip(CircleShape)
                            .background(if (selected) colors.accent else colors.textSecondary.copy(alpha = 0.35f)),
                    )
                }
            }
        }
    }
}

@Composable
private fun ComickContinueSection(
    items: List<HomeHubHistory>,
    onItemClick: (HomeHubHistory) -> Unit,
    onSeeAllClick: () -> Unit,
) {
    val colors = AuroraTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ComickSectionHeader(
            title = stringResource(AYMR.strings.comick_home_continue_title),
            actionLabel = "History",
            onActionClick = onSeeAllClick,
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(
                items = items,
                key = { "${it.section.key}_${it.entryId}" },
            ) { item ->
                Column(
                    modifier = Modifier
                        .width(114.dp)
                        .clickable { onItemClick(item) },
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(0.70f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.cardBackground)
                            .border(1.dp, colors.divider, RoundedCornerShape(12.dp)),
                    ) {
                        AsyncImage(
                            model = item.coverData,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)),
                                        startY = 120f,
                                    ),
                                ),
                        )
                        Box(modifier = Modifier.padding(6.dp).align(Alignment.TopStart)) {
                            MediaTypeBadge(section = item.section, compact = true)
                        }
                        val prefix = if (item.section == HomeHubSection.Anime) "Ep." else "Ch."
                        Text(
                            text = "$prefix ${formatChapterNumber(item.progressNumber)}",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    }
                    Text(
                        text = item.title,
                        color = colors.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 15.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun ComickLatestUpdatesCard(
    items: List<ComickUpdateItem>,
    onItemClick: (ComickUpdateItem) -> Unit,
) {
    val colors = AuroraTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(colors.cardBackground)
            .border(1.dp, colors.divider, RoundedCornerShape(16.dp)),
    ) {
        items.forEachIndexed { index, item ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onItemClick(item) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AsyncImage(
                    model = item.coverData,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(46.dp)
                        .height(64.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.divider.copy(alpha = 0.3f)),
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        MediaTypeBadge(section = item.section, compact = true)
                        Text(
                            text = item.title,
                            color = colors.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Text(
                        text = item.chapterName,
                        color = if (!item.readOrSeen) colors.accent else colors.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = if (!item.readOrSeen) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (!item.scanlator.isNullOrBlank()) {
                            Text(
                                text = item.scanlator,
                                color = colors.textSecondary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Text(
                                text = "•",
                                color = colors.textSecondary.copy(alpha = 0.6f),
                                fontSize = 11.sp,
                            )
                        }
                        val timeText = remember(item.dateFetch) {
                            DateUtils.getRelativeTimeSpanString(
                                item.dateFetch,
                                System.currentTimeMillis(),
                                DateUtils.MINUTE_IN_MILLIS,
                                DateUtils.FORMAT_ABBREV_RELATIVE,
                            ).toString()
                        }
                        Text(
                            text = timeText,
                            color = colors.textSecondary.copy(alpha = 0.8f),
                            fontSize = 11.sp,
                            maxLines = 1,
                        )
                    }
                }

                if (!item.readOrSeen) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(colors.accent),
                    )
                }
            }

            if (index < items.lastIndex) {
                HorizontalDivider(
                    color = colors.divider.copy(alpha = 0.6f),
                    thickness = 0.5.dp,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun ComickPopularGridRow(
    rowItems: List<ComickPopularItem>,
    onItemClick: (ComickPopularItem) -> Unit,
) {
    val colors = AuroraTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        rowItems.forEach { item ->
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onItemClick(item) },
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(0.70f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.cardBackground)
                        .border(1.dp, colors.divider, RoundedCornerShape(12.dp)),
                ) {
                    AsyncImage(
                        model = item.coverData,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    val rankBg = when (item.rank) {
                        1 -> colors.accent
                        2 -> colors.accent.copy(alpha = 0.78f)
                        3 -> colors.accent.copy(alpha = 0.58f)
                        else -> Color.Black.copy(alpha = 0.68f)
                    }
                    val rankFg = if (item.rank <= 3) Color.Black else Color.White
                    Text(
                        text = "#${item.rank}",
                        color = rankFg,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(rankBg)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp),
                    ) {
                        MediaTypeBadge(section = item.section, compact = true)
                    }
                }

                Text(
                    text = item.title,
                    color = colors.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 15.sp,
                )
                if (!item.subtitle.isNullOrBlank()) {
                    Text(
                        text = item.subtitle,
                        color = colors.textSecondary,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        repeat(3 - rowItems.size) {
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun ComickSectionHeader(
    title: String,
    actionLabel: String,
    onActionClick: () -> Unit,
) {
    val colors = AuroraTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = colors.textPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
        )
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onActionClick)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = actionLabel,
                color = colors.accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Composable
private fun MediaTypeBadge(
    section: HomeHubSection,
    compact: Boolean = false,
) {
    val label = when (section) {
        HomeHubSection.Anime -> if (compact) "A" else "ANIME"
        HomeHubSection.Manga -> if (compact) "M" else "MANGA"
        HomeHubSection.Novel -> if (compact) "N" else "NOVEL"
    }
    val bg = when (section) {
        HomeHubSection.Anime -> Color(0xFF0EA5E9).copy(alpha = 0.88f)
        HomeHubSection.Manga -> Color(0xFF2563EB).copy(alpha = 0.88f)
        HomeHubSection.Novel -> Color(0xFF9333EA).copy(alpha = 0.88f)
    }
    Text(
        text = label,
        color = Color.White,
        fontSize = 9.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = 0.5.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(bg)
            .padding(horizontal = if (compact) 5.dp else 7.dp, vertical = 2.dp),
    )
}

@Composable
private fun ComickEmptyHomeCard(
    hasSearchQuery: Boolean,
    onBrowseSources: () -> Unit,
    onGlobalSearch: () -> Unit,
) {
    val colors = AuroraTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(colors.cardBackground)
            .border(1.dp, colors.divider, RoundedCornerShape(18.dp))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.AutoStories,
            contentDescription = null,
            tint = colors.accent,
            modifier = Modifier.size(40.dp),
        )
        Text(
            text = if (hasSearchQuery) "No matching titles on Home" else "Your discovery hub is ready",
            color = colors.textPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = if (hasSearchQuery) {
                "Try searching across all installed sources."
            } else {
                "Browse sources to add anime, manga, and novels to your library, or search globally."
            },
            color = colors.textSecondary,
            fontSize = 13.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = if (hasSearchQuery) onGlobalSearch else onBrowseSources,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accent,
                    contentColor = Color.Black,
                ),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(
                    imageVector = if (hasSearchQuery) Icons.Default.Search else Icons.Default.Explore,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (hasSearchQuery) "Global Search" else "Browse Sources",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                )
            }
        }
    }
}
