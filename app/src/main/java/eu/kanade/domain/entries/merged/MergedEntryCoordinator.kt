package eu.kanade.domain.entries.merged

import eu.kanade.domain.entries.anime.model.toSAnime
import eu.kanade.domain.entries.manga.model.toSManga
import eu.kanade.domain.entries.novel.model.toSNovel
import eu.kanade.domain.items.chapter.interactor.SyncChaptersWithSource
import eu.kanade.domain.items.episode.interactor.SyncEpisodesWithSource
import eu.kanade.domain.items.novelchapter.interactor.SyncNovelChaptersWithSource
import eu.kanade.presentation.entries.components.MergedReferenceDisplayItem
import eu.kanade.presentation.entries.components.MergedSourceCandidate
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.novelsource.NovelSource
import eu.kanade.tachiyomi.novelsource.model.NovelFilterList
import eu.kanade.tachiyomi.source.MangaSource
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.util.manga.getMangaUpdateLocked
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import tachiyomi.domain.entries.anime.interactor.NetworkToLocalAnime
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.anime.repository.AnimeRepository
import tachiyomi.domain.entries.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.entries.manga.repository.MangaRepository
import tachiyomi.domain.entries.novel.interactor.NetworkToLocalNovel
import tachiyomi.domain.entries.novel.model.Novel
import tachiyomi.domain.entries.novel.repository.NovelRepository
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.domain.source.manga.service.MangaSourceManager
import tachiyomi.domain.source.novel.service.NovelSourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class MergedEntryCoordinator(
    private val mangaSourceManager: MangaSourceManager = Injekt.get(),
    private val animeSourceManager: AnimeSourceManager = Injekt.get(),
    private val novelSourceManager: NovelSourceManager = Injekt.get(),
    private val mangaRepository: MangaRepository = Injekt.get(),
    private val animeRepository: AnimeRepository = Injekt.get(),
    private val novelRepository: NovelRepository = Injekt.get(),
    private val networkToLocalManga: NetworkToLocalManga = Injekt.get(),
    private val networkToLocalAnime: NetworkToLocalAnime = Injekt.get(),
    private val networkToLocalNovel: NetworkToLocalNovel = Injekt.get(),
    private val syncChaptersWithSource: SyncChaptersWithSource = Injekt.get(),
    private val syncEpisodesWithSource: SyncEpisodesWithSource = Injekt.get(),
    private val syncNovelChaptersWithSource: SyncNovelChaptersWithSource = Injekt.get(),
    private val mangaMergedRepository: MangaMergedRepository = Injekt.get(),
    private val animeMergedRepository: AnimeMergedRepository = Injekt.get(),
    private val novelMergedRepository: NovelMergedRepository = Injekt.get(),
) {

    fun toMangaDisplayItems(refs: List<MergedEntryReference>): List<MergedReferenceDisplayItem> {
        return refs.map { ref ->
            val srcName = mangaSourceManager.getOrStub(ref.sourceId).name
            MergedReferenceDisplayItem(ref = ref, sourceName = srcName)
        }
    }

    fun toAnimeDisplayItems(refs: List<MergedEntryReference>): List<MergedReferenceDisplayItem> {
        return refs.map { ref ->
            val srcName = animeSourceManager.getOrStub(ref.sourceId).name
            MergedReferenceDisplayItem(ref = ref, sourceName = srcName)
        }
    }

    fun toNovelDisplayItems(refs: List<MergedEntryReference>): List<MergedReferenceDisplayItem> {
        return refs.map { ref ->
            val srcName = novelSourceManager.getOrStub(ref.sourceId).name
            MergedReferenceDisplayItem(ref = ref, sourceName = srcName)
        }
    }

    suspend fun searchMangaCandidates(
        query: String,
        excludeSourceId: Long,
        excludeEntryUrl: String,
    ): List<MergedSourceCandidate> = withContext(Dispatchers.IO) {
        val sources = mangaSourceManager.getCatalogueSources().take(18)
        coroutineScope {
            sources.map { src ->
                async {
                    withTimeoutOrNull(4_500L) {
                        runCatching {
                            src.getSearchManga(1, query, FilterList()).mangas
                                .filterNot { src.id == excludeSourceId && it.url == excludeEntryUrl }
                                .take(3)
                                .map {
                                    MergedSourceCandidate(
                                        sourceId = src.id,
                                        sourceName = src.name,
                                        entryUrl = it.url,
                                        entryTitle = it.title,
                                    )
                                }
                        }.getOrDefault(emptyList())
                    }.orEmpty()
                }
            }.awaitAll().flatten()
        }
    }

    suspend fun searchAnimeCandidates(
        query: String,
        excludeSourceId: Long,
        excludeEntryUrl: String,
    ): List<MergedSourceCandidate> = withContext(Dispatchers.IO) {
        val sources = animeSourceManager.getCatalogueSources().take(18)
        coroutineScope {
            sources.map { src ->
                async {
                    withTimeoutOrNull(4_500L) {
                        runCatching {
                            src.getSearchAnime(1, query, AnimeFilterList()).animes
                                .filterNot { src.id == excludeSourceId && it.url == excludeEntryUrl }
                                .take(3)
                                .map {
                                    MergedSourceCandidate(
                                        sourceId = src.id,
                                        sourceName = src.name,
                                        entryUrl = it.url,
                                        entryTitle = it.title,
                                    )
                                }
                        }.getOrDefault(emptyList())
                    }.orEmpty()
                }
            }.awaitAll().flatten()
        }
    }

    suspend fun searchNovelCandidates(
        query: String,
        excludeSourceId: Long,
        excludeEntryUrl: String,
    ): List<MergedSourceCandidate> = withContext(Dispatchers.IO) {
        val sources = novelSourceManager.getCatalogueSources().take(18)
        coroutineScope {
            sources.map { src ->
                async {
                    withTimeoutOrNull(4_500L) {
                        runCatching {
                            src.getSearchNovels(1, query, NovelFilterList()).novels
                                .filterNot { src.id == excludeSourceId && it.url == excludeEntryUrl }
                                .take(3)
                                .map {
                                    MergedSourceCandidate(
                                        sourceId = src.id,
                                        sourceName = src.name,
                                        entryUrl = it.url,
                                        entryTitle = it.title,
                                    )
                                }
                        }.getOrDefault(emptyList())
                    }.orEmpty()
                }
            }.awaitAll().flatten()
        }
    }

    suspend fun addMergedManga(mergeId: Long, candidate: MergedSourceCandidate) = withContext(Dispatchers.IO) {
        val persisted = networkToLocalManga.await(
            Manga.create().copy(
                source = candidate.sourceId,
                url = candidate.entryUrl,
                title = candidate.entryTitle,
                favorite = false,
            ),
        )
        mangaMergedRepository.insert(
            mergeId = mergeId,
            entryId = persisted.id,
            sourceId = candidate.sourceId,
            entryUrl = candidate.entryUrl,
            entryTitle = candidate.entryTitle,
        )
        syncMergedMangaEntry(persisted, mangaSourceManager.get(candidate.sourceId), manualFetch = true)
    }

    suspend fun refreshMergedManga(mergeId: Long) = withContext(Dispatchers.IO) {
        val refs = mangaMergedRepository.getAll(mergeId).filter { it.getUpdates }
        refs.forEach { ref ->
            val entry = mangaRepository.getMangaById(ref.entryId) ?: return@forEach
            syncMergedMangaEntry(entry, mangaSourceManager.get(ref.sourceId), manualFetch = false)
        }
    }

    private suspend fun syncMergedMangaEntry(
        entry: Manga,
        source: MangaSource?,
        manualFetch: Boolean,
    ) {
        source ?: return
        runCatching {
            val remote = source.getMangaUpdateLocked(
                manga = entry.toSManga(),
                chapters = emptyList(),
                fetchDetails = false,
                fetchChapters = true,
            )
            syncChaptersWithSource.await(remote.chapters, entry, source, manualFetch)
        }
    }

    suspend fun addMergedAnime(mergeId: Long, candidate: MergedSourceCandidate) = withContext(Dispatchers.IO) {
        val persisted = networkToLocalAnime.await(
            Anime.create().copy(
                source = candidate.sourceId,
                url = candidate.entryUrl,
                title = candidate.entryTitle,
                favorite = false,
            ),
        )
        animeMergedRepository.insert(
            mergeId = mergeId,
            entryId = persisted.id,
            sourceId = candidate.sourceId,
            entryUrl = candidate.entryUrl,
            entryTitle = candidate.entryTitle,
        )
        syncMergedAnimeEntry(persisted, animeSourceManager.get(candidate.sourceId), manualFetch = true)
    }

    suspend fun refreshMergedAnime(mergeId: Long) = withContext(Dispatchers.IO) {
        val refs = animeMergedRepository.getAll(mergeId).filter { it.getUpdates }
        refs.forEach { ref ->
            val entry = animeRepository.getAnimeById(ref.entryId) ?: return@forEach
            syncMergedAnimeEntry(entry, animeSourceManager.get(ref.sourceId), manualFetch = false)
        }
    }

    private suspend fun syncMergedAnimeEntry(
        entry: Anime,
        source: AnimeSource?,
        manualFetch: Boolean,
    ) {
        source ?: return
        runCatching {
            val episodes = source.getEpisodeList(entry.toSAnime())
            syncEpisodesWithSource.await(episodes, entry, source, manualFetch)
        }
    }

    suspend fun addMergedNovel(mergeId: Long, candidate: MergedSourceCandidate) = withContext(Dispatchers.IO) {
        val persisted = networkToLocalNovel.await(
            Novel.create().copy(
                source = candidate.sourceId,
                url = candidate.entryUrl,
                title = candidate.entryTitle,
                favorite = false,
            ),
        )
        novelMergedRepository.insert(
            mergeId = mergeId,
            entryId = persisted.id,
            sourceId = candidate.sourceId,
            entryUrl = candidate.entryUrl,
            entryTitle = candidate.entryTitle,
        )
        syncMergedNovelEntry(persisted, novelSourceManager.get(candidate.sourceId), manualFetch = true)
    }

    suspend fun refreshMergedNovel(mergeId: Long) = withContext(Dispatchers.IO) {
        val refs = novelMergedRepository.getAll(mergeId).filter { it.getUpdates }
        refs.forEach { ref ->
            val entry = novelRepository.getNovelById(ref.entryId) ?: return@forEach
            syncMergedNovelEntry(entry, novelSourceManager.get(ref.sourceId), manualFetch = false)
        }
    }

    private suspend fun syncMergedNovelEntry(
        entry: Novel,
        source: NovelSource?,
        manualFetch: Boolean,
    ) {
        source ?: return
        runCatching {
            val chapters = source.getChapterList(entry.toSNovel())
            syncNovelChaptersWithSource.await(chapters, entry, source, manualFetch)
        }
    }
}
