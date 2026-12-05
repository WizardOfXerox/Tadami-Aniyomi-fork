package eu.kanade.tachiyomi.ui.updates.queue

import android.app.Application
import android.content.Context
import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.data.library.anime.AnimeLibraryUpdateJob
import eu.kanade.tachiyomi.data.library.manga.MangaLibraryUpdateJob
import eu.kanade.tachiyomi.data.library.novel.NovelLibraryUpdateJob
import eu.kanade.tachiyomi.data.library.novel.NovelAutoUpdateSkipReason
import eu.kanade.tachiyomi.data.library.novel.getNovelAutoUpdateSkipReason
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.entries.EntryCover
import tachiyomi.domain.entries.anime.interactor.AnimeFetchInterval
import tachiyomi.domain.entries.anime.interactor.GetLibraryAnime
import eu.kanade.tachiyomi.animesource.model.AnimeUpdateStrategy
import tachiyomi.domain.entries.anime.model.asAnimeCover
import tachiyomi.domain.entries.manga.interactor.GetLibraryManga
import tachiyomi.domain.entries.manga.interactor.MangaFetchInterval
import tachiyomi.domain.entries.manga.model.asMangaCover
import tachiyomi.domain.entries.novel.interactor.GetLibraryNovel
import tachiyomi.domain.entries.novel.interactor.NovelFetchInterval
import tachiyomi.domain.entries.novel.model.asNovelCover
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.library.service.LibraryPreferences.Companion.ENTRY_HAS_UNVIEWED
import tachiyomi.domain.library.service.LibraryPreferences.Companion.ENTRY_NON_COMPLETED
import tachiyomi.domain.library.service.LibraryPreferences.Companion.ENTRY_NON_VIEWED
import tachiyomi.domain.library.service.LibraryPreferences.Companion.ENTRY_OUTSIDE_RELEASE_PERIOD
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.domain.source.manga.service.MangaSourceManager
import tachiyomi.domain.source.novel.service.NovelSourceManager
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.source.local.entries.anime.isLocal
import tachiyomi.source.local.entries.manga.isLocal
import eu.kanade.tachiyomi.source.model.UpdateStrategy
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.ZonedDateTime

enum class UpdateQueueMedia {
    MANGA,
    ANIME,
    NOVEL,
}

@Immutable
data class UpdateQueueItem(
    val id: Long,
    val media: UpdateQueueMedia,
    val title: String,
    val sourceName: String,
    val coverData: EntryCover,
    val nextUpdateMillis: Long,
    val skipReason: String?,
)

@Immutable
data class ToBeUpdatedState(
    val isLoading: Boolean = true,
    val selectedMedia: UpdateQueueMedia = UpdateQueueMedia.MANGA,
    val queuedByMedia: Map<UpdateQueueMedia, ImmutableList<UpdateQueueItem>> = emptyMap(),
    val skippedByMedia: Map<UpdateQueueMedia, ImmutableList<UpdateQueueItem>> = emptyMap(),
)

class ToBeUpdatedScreenModel(
    private val context: Application = Injekt.get(),
    private val libraryPreferences: LibraryPreferences = Injekt.get(),
    private val getLibraryManga: GetLibraryManga = Injekt.get(),
    private val getLibraryAnime: GetLibraryAnime = Injekt.get(),
    private val getLibraryNovel: GetLibraryNovel = Injekt.get(),
    private val mangaSourceManager: MangaSourceManager = Injekt.get(),
    private val animeSourceManager: AnimeSourceManager = Injekt.get(),
    private val novelSourceManager: NovelSourceManager = Injekt.get(),
    private val mangaFetchInterval: MangaFetchInterval = Injekt.get(),
    private val animeFetchInterval: AnimeFetchInterval = Injekt.get(),
    private val novelFetchInterval: NovelFetchInterval = Injekt.get(),
) : StateScreenModel<ToBeUpdatedState>(ToBeUpdatedState()) {

    init {
        refresh()
    }

    fun selectMedia(media: UpdateQueueMedia) {
        mutableState.update { it.copy(selectedMedia = media) }
    }

    fun forceUpdateEntry(appContext: Context, item: UpdateQueueItem) {
        screenModelScope.launch {
            when (item.media) {
                UpdateQueueMedia.MANGA -> MangaLibraryUpdateJob.startNow(appContext, entryIds = longArrayOf(item.id))
                UpdateQueueMedia.ANIME -> AnimeLibraryUpdateJob.startNow(appContext, entryIds = longArrayOf(item.id))
                UpdateQueueMedia.NOVEL -> NovelLibraryUpdateJob.startNow(appContext, entryIds = longArrayOf(item.id))
            }
        }
    }

    fun refresh() {
        mutableState.update { it.copy(isLoading = true) }
        screenModelScope.launchIO {
            val now = ZonedDateTime.now()
            val restrictions = libraryPreferences.autoUpdateItemRestrictions().get()
            val excludedCategoryReason = context.stringResource(AYMR.strings.update_queue_excluded_category)

            val (mangaQueued, mangaSkipped) = buildMangaQueue(now, restrictions, excludedCategoryReason)
            val (animeQueued, animeSkipped) = buildAnimeQueue(now, restrictions, excludedCategoryReason)
            val (novelQueued, novelSkipped) = buildNovelQueue(now, restrictions, excludedCategoryReason)

            mutableState.update {
                it.copy(
                    isLoading = false,
                    queuedByMedia = mapOf(
                        UpdateQueueMedia.MANGA to mangaQueued.toImmutableList(),
                        UpdateQueueMedia.ANIME to animeQueued.toImmutableList(),
                        UpdateQueueMedia.NOVEL to novelQueued.toImmutableList(),
                    ),
                    skippedByMedia = mapOf(
                        UpdateQueueMedia.MANGA to mangaSkipped.toImmutableList(),
                        UpdateQueueMedia.ANIME to animeSkipped.toImmutableList(),
                        UpdateQueueMedia.NOVEL to novelSkipped.toImmutableList(),
                    ),
                )
            }
        }
    }

    private suspend fun buildMangaQueue(
        now: ZonedDateTime,
        restrictions: Set<String>,
        excludedCategoryReason: String,
    ): Pair<List<UpdateQueueItem>, List<UpdateQueueItem>> {
        val libraryManga = getLibraryManga.await()
        val categoriesToInclude = libraryPreferences.mangaUpdateCategories().get().mapTo(HashSet()) { it.toLong() }
        val categoriesToExclude = libraryPreferences.mangaUpdateCategoriesExclude().get().mapTo(HashSet()) { it.toLong() }
        val excludedIds = if (categoriesToExclude.isEmpty()) {
            emptySet()
        } else {
            libraryManga.asSequence().filter { it.category in categoriesToExclude }.mapTo(HashSet()) { it.manga.id }
        }
        val includedIds = libraryManga.asSequence()
            .filter { categoriesToInclude.isEmpty() || it.category in categoriesToInclude }
            .filterNot { it.manga.id in excludedIds }
            .mapTo(HashSet()) { it.manga.id }

        val (_, upperBound) = mangaFetchInterval.getWindow(now)
        val queued = mutableListOf<UpdateQueueItem>()
        val skipped = mutableListOf<UpdateQueueItem>()

        libraryManga.distinctBy { it.manga.id }.forEach { item ->
            val reason = when {
                item.manga.isLocal() -> null
                item.manga.id !in includedIds -> excludedCategoryReason
                item.manga.updateStrategy != UpdateStrategy.ALWAYS_UPDATE ->
                    context.stringResource(MR.strings.skipped_reason_not_always_update)
                ENTRY_NON_COMPLETED in restrictions && item.manga.status.toInt() == SManga.COMPLETED ->
                    context.stringResource(MR.strings.skipped_reason_completed)
                ENTRY_HAS_UNVIEWED in restrictions && item.unreadCount != 0L ->
                    context.stringResource(MR.strings.skipped_reason_not_caught_up)
                ENTRY_NON_VIEWED in restrictions && item.totalChapters > 0L && !item.hasStarted ->
                    context.stringResource(MR.strings.skipped_reason_not_started)
                ENTRY_OUTSIDE_RELEASE_PERIOD in restrictions && item.manga.nextUpdate > upperBound ->
                    context.stringResource(MR.strings.skipped_reason_not_in_release_period)
                else -> null
            }
            if (item.manga.isLocal()) return@forEach
            val queueItem = UpdateQueueItem(
                id = item.manga.id,
                media = UpdateQueueMedia.MANGA,
                title = item.manga.displayTitle,
                sourceName = mangaSourceManager.getOrStub(item.manga.source).name,
                coverData = item.manga.asMangaCover(),
                nextUpdateMillis = item.manga.nextUpdate,
                skipReason = reason,
            )
            if (reason == null) queued.add(queueItem) else skipped.add(queueItem)
        }
        return queued.sortedBy { it.nextUpdateMillis } to skipped.sortedBy { it.title.lowercase() }
    }

    private suspend fun buildAnimeQueue(
        now: ZonedDateTime,
        restrictions: Set<String>,
        excludedCategoryReason: String,
    ): Pair<List<UpdateQueueItem>, List<UpdateQueueItem>> {
        val libraryAnime = getLibraryAnime.await()
        val categoriesToInclude = libraryPreferences.animeUpdateCategories().get().mapTo(HashSet()) { it.toLong() }
        val categoriesToExclude = libraryPreferences.animeUpdateCategoriesExclude().get().mapTo(HashSet()) { it.toLong() }
        val excludedIds = if (categoriesToExclude.isEmpty()) {
            emptySet()
        } else {
            libraryAnime.asSequence().filter { it.category in categoriesToExclude }.mapTo(HashSet()) { it.anime.id }
        }
        val includedIds = libraryAnime.asSequence()
            .filter { categoriesToInclude.isEmpty() || it.category in categoriesToInclude }
            .filterNot { it.anime.id in excludedIds }
            .mapTo(HashSet()) { it.anime.id }

        val (_, upperBound) = animeFetchInterval.getWindow(now)
        val queued = mutableListOf<UpdateQueueItem>()
        val skipped = mutableListOf<UpdateQueueItem>()

        libraryAnime.distinctBy { it.anime.id }.forEach { item ->
            if (item.anime.isLocal()) return@forEach
            val reason = when {
                item.anime.id !in includedIds -> excludedCategoryReason
                item.anime.updateStrategy != AnimeUpdateStrategy.ALWAYS_UPDATE ->
                    context.stringResource(MR.strings.skipped_reason_not_always_update)
                ENTRY_NON_COMPLETED in restrictions && item.anime.status.toInt() == SAnime.COMPLETED ->
                    context.stringResource(MR.strings.skipped_reason_completed)
                ENTRY_HAS_UNVIEWED in restrictions && item.unseenCount != 0L ->
                    context.stringResource(MR.strings.skipped_reason_not_caught_up)
                ENTRY_NON_VIEWED in restrictions && item.totalCount > 0L && !item.hasStarted ->
                    context.stringResource(MR.strings.skipped_reason_not_started)
                ENTRY_OUTSIDE_RELEASE_PERIOD in restrictions && item.anime.nextUpdate > upperBound ->
                    context.stringResource(MR.strings.skipped_reason_not_in_release_period)
                else -> null
            }
            val queueItem = UpdateQueueItem(
                id = item.anime.id,
                media = UpdateQueueMedia.ANIME,
                title = item.anime.displayTitle,
                sourceName = animeSourceManager.getOrStub(item.anime.source).name,
                coverData = item.anime.asAnimeCover(),
                nextUpdateMillis = item.anime.nextUpdate,
                skipReason = reason,
            )
            if (reason == null) queued.add(queueItem) else skipped.add(queueItem)
        }
        return queued.sortedBy { it.nextUpdateMillis } to skipped.sortedBy { it.title.lowercase() }
    }

    private suspend fun buildNovelQueue(
        now: ZonedDateTime,
        restrictions: Set<String>,
        excludedCategoryReason: String,
    ): Pair<List<UpdateQueueItem>, List<UpdateQueueItem>> {
        val libraryNovel = getLibraryNovel.await()
        val categoriesToInclude = libraryPreferences.novelUpdateCategories().get().mapTo(HashSet()) { it.toLong() }
        val categoriesToExclude = libraryPreferences.novelUpdateCategoriesExclude().get().mapTo(HashSet()) { it.toLong() }
        val excludedIds = if (categoriesToExclude.isEmpty()) {
            emptySet()
        } else {
            libraryNovel.asSequence().filter { it.category in categoriesToExclude }.mapTo(HashSet()) { it.novel.id }
        }
        val includedIds = libraryNovel.asSequence()
            .filter { categoriesToInclude.isEmpty() || it.category in categoriesToInclude }
            .filterNot { it.novel.id in excludedIds }
            .mapTo(HashSet()) { it.novel.id }

        val (_, upperBound) = novelFetchInterval.getWindow(now)
        val queued = mutableListOf<UpdateQueueItem>()
        val skipped = mutableListOf<UpdateQueueItem>()

        libraryNovel.distinctBy { it.novel.id }.forEach { item ->
            val reason = if (item.novel.id !in includedIds) {
                excludedCategoryReason
            } else {
                when (getNovelAutoUpdateSkipReason(item, restrictions, upperBound)) {
                    NovelAutoUpdateSkipReason.NOT_ALWAYS_UPDATE ->
                        context.stringResource(MR.strings.skipped_reason_not_always_update)
                    NovelAutoUpdateSkipReason.COMPLETED ->
                        context.stringResource(MR.strings.skipped_reason_completed)
                    NovelAutoUpdateSkipReason.HAS_UNREAD ->
                        context.stringResource(MR.strings.skipped_reason_not_caught_up)
                    NovelAutoUpdateSkipReason.NOT_STARTED ->
                        context.stringResource(MR.strings.skipped_reason_not_started)
                    NovelAutoUpdateSkipReason.OUTSIDE_RELEASE_PERIOD ->
                        context.stringResource(MR.strings.skipped_reason_not_in_release_period)
                    null -> null
                }
            }
            val queueItem = UpdateQueueItem(
                id = item.novel.id,
                media = UpdateQueueMedia.NOVEL,
                title = item.novel.displayTitle,
                sourceName = novelSourceManager.getOrStub(item.novel.source).name,
                coverData = item.novel.asNovelCover(),
                nextUpdateMillis = item.novel.nextUpdate,
                skipReason = reason,
            )
            if (reason == null) queued.add(queueItem) else skipped.add(queueItem)
        }
        return queued.sortedBy { it.nextUpdateMillis } to skipped.sortedBy { it.title.lowercase() }
    }
}
