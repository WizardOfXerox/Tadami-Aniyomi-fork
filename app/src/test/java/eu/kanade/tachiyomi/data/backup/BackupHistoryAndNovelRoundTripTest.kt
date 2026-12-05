package eu.kanade.tachiyomi.data.backup

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import `data`.Chapters
import `data`.History
import `data`.Mangas
import dataanime.Animehistory
import dataanime.Animes
import dataanime.Episodes
import dataanime.Reels_album_watched
import dataanime.Reels_albums
import dataanime.Reels_candidate
import dataanime.Reels_consumption
import dataanime.Reels_favorites
import dataanime.Reels_follows
import dataanime.Reels_hidden
import dataanime.Reels_watch_history
import datanovel.Novel_chapters
import datanovel.Novel_history
import datanovel.Novels
import eu.kanade.tachiyomi.animesource.model.AnimeUpdateStrategy
import eu.kanade.tachiyomi.animesource.model.FetchType
import eu.kanade.tachiyomi.data.backup.create.BackupOptions
import eu.kanade.tachiyomi.data.backup.create.BackupPayloadEmitter
import eu.kanade.tachiyomi.data.backup.create.creators.AnimeBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.MangaBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.NovelBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.ReelsWatchHistoryBackupCreator
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupAnime
import eu.kanade.tachiyomi.data.backup.models.BackupAnimeHistory
import eu.kanade.tachiyomi.data.backup.models.BackupHistory
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupNovel
import eu.kanade.tachiyomi.data.backup.models.BackupReelsWatchHistory
import eu.kanade.tachiyomi.data.backup.restore.RestoreOptions
import eu.kanade.tachiyomi.data.backup.restore.restorers.ReelsWatchHistoryRestorer
import eu.kanade.tachiyomi.source.model.UpdateStrategy
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.jupiter.api.Test
import tachiyomi.data.AnimeUpdateStrategyColumnAdapter
import tachiyomi.data.Database
import tachiyomi.data.DateColumnAdapter
import tachiyomi.data.FetchTypeColumnAdapter
import tachiyomi.data.MangaUpdateStrategyColumnAdapter
import tachiyomi.data.MemoColumnAdapter
import tachiyomi.data.StringListColumnAdapter
import tachiyomi.data.achievement.handler.AchievementEventBus
import tachiyomi.data.book.novel.NovelBookStateRepositoryImpl
import tachiyomi.data.entries.anime.AnimeRepositoryImpl
import tachiyomi.data.entries.manga.MangaRepositoryImpl
import tachiyomi.data.entries.novel.NovelRepositoryImpl
import tachiyomi.data.handlers.anime.AndroidAnimeDatabaseHandler
import tachiyomi.data.handlers.manga.AndroidMangaDatabaseHandler
import tachiyomi.data.handlers.novel.AndroidNovelDatabaseHandler
import tachiyomi.data.reels.anime.ReelsWatchRepositoryImpl
import tachiyomi.domain.book.novel.interactor.GetNovelBookState
import tachiyomi.domain.reels.anime.model.ReelsWatchEntry
import tachiyomi.mi.data.AnimeDatabase
import tachiyomi.novel.data.NovelDatabase
import java.io.ByteArrayOutputStream
import java.util.Date

class BackupHistoryAndNovelRoundTripTest {

    private companion object {
        init {
            Class.forName("org.sqlite.JDBC")
        }
    }

    private fun openMangaDb(): Triple<JdbcSqliteDriver, Database, AndroidMangaDatabaseHandler> {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        Database.Schema.create(driver)
        val db = Database(
            driver = driver,
            historyAdapter = History.Adapter(last_readAdapter = DateColumnAdapter),
            chaptersAdapter = Chapters.Adapter(memoAdapter = MemoColumnAdapter),
            mangasAdapter = Mangas.Adapter(
                memoAdapter = MemoColumnAdapter,
                genreAdapter = StringListColumnAdapter,
                custom_genreAdapter = StringListColumnAdapter,
                update_strategyAdapter = MangaUpdateStrategyColumnAdapter,
            ),
        )
        return Triple(driver, db, AndroidMangaDatabaseHandler(db, driver, Dispatchers.Default, Dispatchers.Default))
    }

    private fun openAnimeDb(): Triple<JdbcSqliteDriver, AnimeDatabase, AndroidAnimeDatabaseHandler> {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        AnimeDatabase.Schema.create(driver)
        val db = AnimeDatabase(
            driver = driver,
            animehistoryAdapter = Animehistory.Adapter(last_seenAdapter = DateColumnAdapter),
            episodesAdapter = Episodes.Adapter(memoAdapter = MemoColumnAdapter),
            animesAdapter = Animes.Adapter(
                memoAdapter = MemoColumnAdapter,
                genreAdapter = StringListColumnAdapter,
                custom_genreAdapter = StringListColumnAdapter,
                update_strategyAdapter = AnimeUpdateStrategyColumnAdapter,
                fetch_typeAdapter = FetchTypeColumnAdapter,
            ),
            reels_favoritesAdapter = Reels_favorites.Adapter(added_atAdapter = DateColumnAdapter),
            reels_followsAdapter = Reels_follows.Adapter(added_atAdapter = DateColumnAdapter),
            reels_watch_historyAdapter = Reels_watch_history.Adapter(watched_atAdapter = DateColumnAdapter),
            reels_hiddenAdapter = Reels_hidden.Adapter(hidden_atAdapter = DateColumnAdapter),
            reels_albumsAdapter = Reels_albums.Adapter(added_atAdapter = DateColumnAdapter),
            reels_album_watchedAdapter = Reels_album_watched.Adapter(marked_atAdapter = DateColumnAdapter),
            reels_consumptionAdapter = Reels_consumption.Adapter(
                watched_qualified_atAdapter = DateColumnAdapter,
                skipped_forward_atAdapter = DateColumnAdapter,
                last_action_atAdapter = DateColumnAdapter,
            ),
            reels_candidateAdapter = Reels_candidate.Adapter(
                discovered_atAdapter = DateColumnAdapter,
                last_validated_atAdapter = DateColumnAdapter,
                retry_afterAdapter = DateColumnAdapter,
            ),
        )
        return Triple(driver, db, AndroidAnimeDatabaseHandler(db, driver, Dispatchers.Default, Dispatchers.Default))
    }

    private fun openNovelDb(): Triple<JdbcSqliteDriver, NovelDatabase, AndroidNovelDatabaseHandler> {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        NovelDatabase.Schema.create(driver)
        val db = NovelDatabase(
            driver = driver,
            novel_historyAdapter = Novel_history.Adapter(last_readAdapter = DateColumnAdapter),
            novel_chaptersAdapter = Novel_chapters.Adapter(memoAdapter = MemoColumnAdapter),
            novelsAdapter = Novels.Adapter(
                memoAdapter = MemoColumnAdapter,
                genreAdapter = StringListColumnAdapter,
                custom_genreAdapter = StringListColumnAdapter,
                update_strategyAdapter = MangaUpdateStrategyColumnAdapter,
            ),
        )
        return Triple(driver, db, AndroidNovelDatabaseHandler(db, driver, Dispatchers.Default, Dispatchers.Default))
    }

    @Test
    fun `non-library entries with history and Book Mode progress are returned by repositories`() {
        runBlocking {
            val eventBus = AchievementEventBus()
            val (mangaDriver, mangaDb, mangaHandler) = openMangaDb()
            val (animeDriver, animeDb, animeHandler) = openAnimeDb()
            val (novelDriver, novelDb, novelHandler) = openNovelDb()
            try {
                mangaDb.mangasQueries.insert(
                    source = 1L,
                    url = "/m-hist",
                    artist = null,
                    author = null,
                    description = null,
                    notes = "",
                    genre = null,
                    title = "History Manga",
                    status = 0L,
                    rating = -1.0,
                    thumbnailUrl = null,
                    favorite = false,
                    pinned = false,
                    lastUpdate = 0L,
                    nextUpdate = 0L,
                    calculateInterval = 0L,
                    initialized = false,
                    viewerFlags = 0L,
                    chapterFlags = 0L,
                    coverLastModified = 0L,
                    dateAdded = 0L,
                    updateStrategy = UpdateStrategy.ALWAYS_UPDATE,
                    version = 0L,
                    memo = kotlinx.serialization.json.JsonObject(emptyMap()),
                    completedAt = null,
                )
                val mangaId = mangaDb.mangasQueries.selectLastInsertedRowId().executeAsOne()
                mangaDb.chaptersQueries.insert(
                    mangaId = mangaId,
                    url = "/m-ch1",
                    name = "Ch 1",
                    scanlator = null,
                    read = false,
                    bookmark = false,
                    lastPageRead = 0L,
                    chapterNumber = 1.0,
                    sourceOrder = 0L,
                    dateFetch = 0L,
                    dateUpload = 0L,
                    version = 0L,
                    memo = kotlinx.serialization.json.JsonObject(emptyMap()),
                )
                val chapterId = mangaDb.chaptersQueries.getChapterByUrlAndMangaId("/m-ch1", mangaId).executeAsOne()._id
                mangaDb.historyQueries.upsert(chapterId, Date(1_700_000_000_000L), 42L)

                val mangaRepo = MangaRepositoryImpl(mangaHandler, eventBus)
                mangaRepo.getReadMangaNotInLibrary().map { it.url } shouldBe listOf("/m-hist")
                mangaRepo.getHistoryMangaNotInLibrary().map { it.url } shouldBe listOf("/m-hist")

                animeDb.animesQueries.insert(
                    source = 2L,
                    url = "/a-hist",
                    artist = null,
                    author = null,
                    description = null,
                    notes = "",
                    genre = null,
                    title = "History Anime",
                    status = 0L,
                    thumbnailUrl = null,
                    favorite = false,
                    pinned = false,
                    lastUpdate = 0L,
                    nextUpdate = 0L,
                    calculateInterval = 0L,
                    initialized = false,
                    viewerFlags = 0L,
                    episodeFlags = 0L,
                    coverLastModified = 0L,
                    dateAdded = 0L,
                    updateStrategy = AnimeUpdateStrategy.ALWAYS_UPDATE,
                    version = 0L,
                    fetchType = FetchType.Episodes,
                    parentId = null,
                    seasonFlags = 0L,
                    seasonNumber = -1.0,
                    seasonSourceOrder = 0L,
                    backgroundUrl = null,
                    backgroundLastModified = 0L,
                    completedAt = null,
                )
                val animeId = animeDb.animesQueries.selectLastInsertedRowId().executeAsOne()
                animeDb.episodesQueries.insert(
                    animeId = animeId,
                    url = "/a-ep1",
                    name = "Ep 1",
                    scanlator = null,
                    seen = false,
                    bookmark = false,
                    lastSecondSeen = 0L,
                    totalSeconds = 0L,
                    episodeNumber = 1.0,
                    sourceOrder = 0L,
                    dateFetch = 0L,
                    dateUpload = 0L,
                    version = 0L,
                    summary = null,
                    previewUrl = null,
                    fillermark = false,
                )
                val episodeId = animeDb.episodesQueries.getEpisodeByUrlAndAnimeId("/a-ep1", animeId).executeAsOne()._id
                animeDb.animehistoryQueries.upsert(episodeId, Date(1_700_000_000_000L))

                val animeRepo = AnimeRepositoryImpl(animeHandler, eventBus)
                animeRepo.getWatchedAnimeNotInLibrary().map { it.url } shouldBe listOf("/a-hist")
                animeRepo.getHistoryAnimeNotInLibrary().map { it.url } shouldBe listOf("/a-hist")

                novelDb.novelsQueries.insert(
                    source = 3L,
                    url = "/n-hist",
                    author = null,
                    description = null,
                    notes = "",
                    genre = null,
                    title = "History Novel",
                    status = 0L,
                    thumbnailUrl = null,
                    favorite = false,
                    lastUpdate = 0L,
                    nextUpdate = 0L,
                    initialized = false,
                    viewerFlags = 0L,
                    chapterFlags = 0L,
                    coverLastModified = 0L,
                    dateAdded = 0L,
                    updateStrategy = UpdateStrategy.ALWAYS_UPDATE,
                    calculateInterval = 0L,
                    pinned = false,
                    version = 0L,
                    completedAt = null,
                )
                val novelHistId = novelDb.novelsQueries.selectLastInsertedRowId().executeAsOne()
                novelDb.novel_chaptersQueries.insert(
                    novelId = novelHistId,
                    url = "/n-ch1",
                    name = "Ch 1",
                    scanlator = null,
                    read = false,
                    bookmark = false,
                    lastPageRead = 0L,
                    chapterNumber = 1.0,
                    sourceOrder = 0L,
                    dateFetch = 0L,
                    dateUpload = 0L,
                    dateUploadRaw = null,
                    version = 0L,
                )
                val novelChapterId = novelDb.novel_chaptersQueries.getChapterByUrlAndNovelId("/n-ch1", novelHistId).executeAsOne()._id
                novelDb.novel_historyQueries.upsert(novelChapterId, Date(1_700_000_000_000L), 33L)

                novelDb.novelsQueries.insert(
                    source = 3L,
                    url = "/n-book",
                    author = null,
                    description = null,
                    notes = "",
                    genre = null,
                    title = "Book Mode Novel",
                    status = 0L,
                    thumbnailUrl = null,
                    favorite = false,
                    lastUpdate = 0L,
                    nextUpdate = 0L,
                    initialized = false,
                    viewerFlags = 0L,
                    chapterFlags = 0L,
                    coverLastModified = 0L,
                    dateAdded = 0L,
                    updateStrategy = UpdateStrategy.ALWAYS_UPDATE,
                    calculateInterval = 0L,
                    pinned = false,
                    version = 0L,
                    completedAt = null,
                )
                val novelBookId = novelDb.novelsQueries.selectLastInsertedRowId().executeAsOne()
                novelDb.novel_booksQueries.upsert(
                    novelId = novelBookId,
                    enabled = true,
                    bookVersion = 1L,
                    sourceId = 3L,
                    chapterSetHash = "h",
                    totalChars = 1000L,
                    chapterCount = 1L,
                    charOffset = 250L,
                    lastChapterId = null,
                    blockIndex = 2L,
                    chapterCharOffset = 0L,
                    progressMigrated = true,
                    complete = false,
                    builtAt = 0L,
                    updatedAt = 100L,
                )

                val novelRepo = NovelRepositoryImpl(novelHandler, eventBus)
                novelRepo.getReadNovelNotInLibrary().map { it.url } shouldContainExactlyInAnyOrder listOf("/n-hist", "/n-book")
                novelRepo.getHistoryNovelNotInLibrary().map { it.url } shouldBe listOf("/n-hist")
            } finally {
                mangaDriver.close()
                animeDriver.close()
                novelDriver.close()
            }
        }
    }

    @Test
    fun `creators include history-referenced chapters and episodes when chapters option is false`() {
        runBlocking {
            val eventBus = AchievementEventBus()
            val (mangaDriver, mangaDb, mangaHandler) = openMangaDb()
            val (animeDriver, animeDb, animeHandler) = openAnimeDb()
            val (novelDriver, novelDb, novelHandler) = openNovelDb()
            try {
                val mangaRepo = MangaRepositoryImpl(mangaHandler, eventBus)
                val animeRepo = AnimeRepositoryImpl(animeHandler, eventBus)
                val novelRepo = NovelRepositoryImpl(novelHandler, eventBus)

                mangaDb.mangasQueries.insert(
                    source = 1L,
                    url = "/m1",
                    artist = null,
                    author = null,
                    description = null,
                    notes = "",
                    genre = null,
                    title = "M1",
                    status = 0L,
                    rating = -1.0,
                    thumbnailUrl = null,
                    favorite = true,
                    pinned = false,
                    lastUpdate = 0L,
                    nextUpdate = 0L,
                    calculateInterval = 0L,
                    initialized = false,
                    viewerFlags = 0L,
                    chapterFlags = 0L,
                    coverLastModified = 0L,
                    dateAdded = 0L,
                    updateStrategy = UpdateStrategy.ALWAYS_UPDATE,
                    version = 0L,
                    memo = kotlinx.serialization.json.JsonObject(emptyMap()),
                    completedAt = null,
                )
                val mangaId = mangaDb.mangasQueries.selectLastInsertedRowId().executeAsOne()
                mangaDb.chaptersQueries.insert(mangaId, "/c-used", "Used", null, false, false, 0L, 1.0, 0L, 0L, 0L, 0L, kotlinx.serialization.json.JsonObject(emptyMap()))
                mangaDb.chaptersQueries.insert(mangaId, "/c-unused", "Unused", null, false, false, 0L, 2.0, 1L, 0L, 0L, 0L, kotlinx.serialization.json.JsonObject(emptyMap()))
                val chUsed = mangaDb.chaptersQueries.getChapterByUrlAndMangaId("/c-used", mangaId).executeAsOne()._id
                val chUnused = mangaDb.chaptersQueries.getChapterByUrlAndMangaId("/c-unused", mangaId).executeAsOne()._id
                mangaDb.historyQueries.upsert(chUsed, Date(1_700_000_000_000L), 10L)
                mangaDb.historyQueries.upsert(chUnused, Date(0L), 0L)

                val backedManga = MangaBackupCreator(mangaHandler)(
                    mangaRepo.getMangaFavorites(),
                    BackupOptions(chapters = false, history = true),
                ).single()
                backedManga.history.map { it.url } shouldBe listOf("/c-used")
                backedManga.chapters.map { it.url } shouldBe listOf("/c-used")

                animeDb.animesQueries.insert(
                    source = 2L,
                    url = "/a1",
                    artist = null,
                    author = null,
                    description = null,
                    notes = "",
                    genre = null,
                    title = "A1",
                    status = 0L,
                    thumbnailUrl = null,
                    favorite = true,
                    pinned = false,
                    lastUpdate = 0L,
                    nextUpdate = 0L,
                    calculateInterval = 0L,
                    initialized = false,
                    viewerFlags = 0L,
                    episodeFlags = 0L,
                    coverLastModified = 0L,
                    dateAdded = 0L,
                    updateStrategy = AnimeUpdateStrategy.ALWAYS_UPDATE,
                    version = 0L,
                    fetchType = FetchType.Episodes,
                    parentId = null,
                    seasonFlags = 0L,
                    seasonNumber = -1.0,
                    seasonSourceOrder = 0L,
                    backgroundUrl = null,
                    backgroundLastModified = 0L,
                    completedAt = null,
                )
                val animeId = animeDb.animesQueries.selectLastInsertedRowId().executeAsOne()
                animeDb.episodesQueries.insert(animeId, "/e-used", "Used", null, false, false, 0L, 0L, 1.0, 0L, 0L, 0L, 0L, null, null, false)
                animeDb.episodesQueries.insert(animeId, "/e-unused", "Unused", null, false, false, 0L, 0L, 2.0, 1L, 0L, 0L, 0L, null, null, false)
                val epUsed = animeDb.episodesQueries.getEpisodeByUrlAndAnimeId("/e-used", animeId).executeAsOne()._id
                val epUnused = animeDb.episodesQueries.getEpisodeByUrlAndAnimeId("/e-unused", animeId).executeAsOne()._id
                animeDb.animehistoryQueries.upsert(epUsed, Date(1_700_000_000_000L))
                animeDb.animehistoryQueries.upsert(epUnused, Date(0L))

                val backedAnime = AnimeBackupCreator(animeHandler)(
                    animeRepo.getAnimeFavorites(),
                    BackupOptions(chapters = false, history = true),
                ).single()
                backedAnime.history.map { it.url } shouldBe listOf("/e-used")
                backedAnime.episodes.map { it.url } shouldBe listOf("/e-used")

                novelDb.novelsQueries.insert(
                    source = 3L,
                    url = "/n1",
                    author = null,
                    description = null,
                    notes = "",
                    genre = null,
                    title = "N1",
                    status = 0L,
                    thumbnailUrl = null,
                    favorite = true,
                    lastUpdate = 0L,
                    nextUpdate = 0L,
                    initialized = false,
                    viewerFlags = 0L,
                    chapterFlags = 0L,
                    coverLastModified = 0L,
                    dateAdded = 0L,
                    updateStrategy = UpdateStrategy.ALWAYS_UPDATE,
                    calculateInterval = 0L,
                    pinned = false,
                    version = 0L,
                    completedAt = null,
                )
                val novelId = novelDb.novelsQueries.selectLastInsertedRowId().executeAsOne()
                novelDb.novel_chaptersQueries.insert(novelId, "/nc-used", "Used", null, false, false, 0L, 1.0, 0L, 0L, 0L, null, 0L)
                novelDb.novel_chaptersQueries.insert(novelId, "/nc-unused", "Unused", null, false, false, 0L, 2.0, 1L, 0L, 0L, null, 0L)
                val ncUsed = novelDb.novel_chaptersQueries.getChapterByUrlAndNovelId("/nc-used", novelId).executeAsOne()._id
                novelDb.novel_historyQueries.upsert(ncUsed, Date(1_700_000_000_000L), 15L)

                val backedNovel = NovelBackupCreator(
                    novelHandler,
                    GetNovelBookState(NovelBookStateRepositoryImpl(novelHandler)),
                )(
                    novelRepo.getNovelFavorites(),
                    BackupOptions(chapters = false, history = true),
                ).single()
                backedNovel.history.map { it.url } shouldBe listOf("/nc-used")
                backedNovel.chapters.map { it.url } shouldBe listOf("/nc-used")
            } finally {
                mangaDriver.close()
                animeDriver.close()
                novelDriver.close()
            }
        }
    }

    @Test
    fun `reels watch history round-trips and merges newer watchedAt`() {
        runBlocking {
            val (srcDriver, _, srcHandler) = openAnimeDb()
            val (dstDriver, _, dstHandler) = openAnimeDb()
            try {
                val srcRepo = ReelsWatchRepositoryImpl(srcHandler)
                val dstRepo = ReelsWatchRepositoryImpl(dstHandler)

                val entry1 = ReelsWatchEntry(
                    videoId = "v1",
                    sourceId = 10L,
                    title = "Reel 1",
                    author = "Author 1",
                    posterUrl = "https://example.com/1.jpg",
                    webUrl = "https://example.com/w1",
                    videoUrl = "https://example.com/1.mp4",
                    durationSec = 30.5,
                    positionMs = 5000L,
                    watchedAt = Date(1_700_000_000_000L),
                )
                val entry2 = entry1.copy(
                    videoId = "v2",
                    title = "Reel 2",
                    videoUrl = "https://example.com/2.mp4",
                    watchedAt = Date(1_700_000_100_000L),
                )
                srcRepo.upsert(entry1)
                srcRepo.upsert(entry2)

                val created = ReelsWatchHistoryBackupCreator(srcRepo)()
                val backup = Backup(backupReelsWatchHistory = created)
                val bytes = ByteArrayOutputStream().also { BackupPayloadEmitter.emitNative(backup, ProtoBuf, it) }.toByteArray()
                val decoded = ProtoBuf.decodeFromByteArray(Backup.serializer(), bytes)
                decoded.backupReelsWatchHistory.size shouldBe 2

                // Destination has older v1 and newer v2.
                dstRepo.upsert(entry1.copy(positionMs = 100L, watchedAt = Date(1_600_000_000_000L)))
                dstRepo.upsert(entry2.copy(positionMs = 9999L, watchedAt = Date(1_800_000_000_000L)))

                ReelsWatchHistoryRestorer(dstRepo).restoreReelsWatchHistory(decoded.backupReelsWatchHistory)

                val v1 = dstRepo.getByVideo("v1", 10L)!!
                val v2 = dstRepo.getByVideo("v2", 10L)!!
                v1.watchedAt.time shouldBe 1_700_000_000_000L
                v1.positionMs shouldBe 5000L
                v2.watchedAt.time shouldBe 1_800_000_000_000L
                v2.positionMs shouldBe 9999L
            } finally {
                srcDriver.close()
                dstDriver.close()
            }
        }
    }

    @Test
    fun `inspection reports historyCount and RestoreOptions history round-trips`() {
        val backup = Backup(
            backupManga = listOf(BackupManga(source = 1L, url = "/m", history = listOf(BackupHistory("/c1", 100L)))),
            backupAnime = listOf(
                BackupAnime(
                    source = 2L,
                    url = "/a",
                    history = listOf(BackupAnimeHistory("/e1", 100L), BackupAnimeHistory("/e2", 200L)),
                ),
            ),
            backupNovel = listOf(BackupNovel(source = 3L, url = "/n", history = listOf(BackupHistory("/n1", 300L)))),
            backupReelsWatchHistory = listOf(
                BackupReelsWatchHistory("v1", 1L, videoUrl = "u1"),
                BackupReelsWatchHistory("v2", 1L, videoUrl = "u2"),
            ),
        )
        val inspection = BackupInspection.of(backup, BackupOrigin.TADAMI)
        inspection.historyCount shouldBe 6
        inspection.isEmpty shouldBe false

        val reelsOnlyInspection = BackupInspection.of(
            Backup(backupReelsWatchHistory = listOf(BackupReelsWatchHistory("v1", 1L, videoUrl = "u1"))),
            BackupOrigin.TADAMI,
        )
        reelsOnlyInspection.isEmpty shouldBe false

        val toggled = RestoreOptions(history = false)
        RestoreOptions.fromBooleanArray(toggled.asBooleanArray()).history shouldBe false
        RestoreOptions.fromBooleanArray(BooleanArray(16) { true }).history shouldBe true
    }
}
