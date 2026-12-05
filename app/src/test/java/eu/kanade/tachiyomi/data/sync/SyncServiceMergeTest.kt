package eu.kanade.tachiyomi.data.sync

import android.content.Context
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupAnime
import eu.kanade.tachiyomi.data.backup.models.BackupAnimeHistory
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupDiscoveryHidden
import eu.kanade.tachiyomi.data.backup.models.BackupDiscoveryTag
import eu.kanade.tachiyomi.data.backup.models.BackupEpisode
import eu.kanade.tachiyomi.data.backup.models.BackupHistory
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupNovel
import eu.kanade.tachiyomi.data.backup.models.BackupNovelBookState
import eu.kanade.tachiyomi.data.backup.models.BackupNovelHighlight
import eu.kanade.tachiyomi.data.backup.models.BackupReelsWatchHistory
import eu.kanade.tachiyomi.data.sync.service.SyncService
import io.mockk.mockk
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.PreferenceStore

class SyncServiceMergeTest {

    private val syncService by lazy {
        TestSyncService(
            context = mockk(relaxed = true),
            json = Json { encodeDefaults = true },
            syncPreferences = SyncPreferences(mockk<PreferenceStore>(relaxed = true)),
        )
    }

    @Test
    fun `testMergeMangaLists keeps local when same device`() {
        val localManga = listOf(
            BackupManga(
                url = "https://example.com/manga/1",
                title = "Manga 1",
                source = 1L,
                version = 2,
            ),
        )
        val remoteManga = emptyList<BackupManga>()

        val result = syncService.mergeMangaPublic(
            localManga,
            remoteManga,
            emptyList(),
            emptyList(),
            emptyList(),
        )

        assertEquals(1, result.size)
        assertEquals("Manga 1", result[0].title)
    }

    @Test
    fun `testMergeMangaLists merges chapters from both sources`() {
        val localManga = listOf(
            BackupManga(
                url = "https://example.com/manga/1",
                title = "Manga 1",
                source = 1L,
                version = 1,
                chapters = listOf(
                    BackupChapter(
                        url = "https://example.com/chapter/1",
                        name = "Chapter 1",
                        chapterNumber = 1F,
                        version = 1,
                    ),
                ),
            ),
        )
        val remoteManga = listOf(
            BackupManga(
                url = "https://example.com/manga/1",
                title = "Manga 1",
                source = 1L,
                version = 1,
                chapters = listOf(
                    BackupChapter(
                        url = "https://example.com/chapter/2",
                        name = "Chapter 2",
                        chapterNumber = 2F,
                        version = 1,
                    ),
                ),
            ),
        )

        val result = syncService.mergeMangaPublic(
            localManga,
            remoteManga,
            emptyList(),
            emptyList(),
            emptyList(),
        )

        assertEquals(1, result.size)
        assertEquals(2, result[0].chapters.size)
    }

    @Test
    fun `testMergeAnimeLists works correctly`() {
        val localAnime = listOf(
            BackupAnime(
                url = "https://example.com/anime/1",
                title = "Anime 1",
                source = 1L,
                version = 1,
                episodes = listOf(
                    BackupEpisode(
                        url = "https://example.com/episode/1",
                        name = "Episode 1",
                        episodeNumber = 1F,
                        version = 1,
                    ),
                ),
            ),
        )
        val remoteAnime = emptyList<BackupAnime>()

        val result = syncService.mergeAnimePublic(
            localAnime,
            remoteAnime,
            emptyList(),
            emptyList(),
            emptyList(),
        )

        assertEquals(1, result.size)
        assertEquals("Anime 1", result[0].title)
    }

    @Test
    fun `testMergeNovelLists works correctly`() {
        val localNovel = listOf(
            BackupNovel(
                url = "https://example.com/novel/1",
                title = "Novel 1",
                source = 1L,
                version = 1,
            ),
        )
        val remoteNovel = emptyList<BackupNovel>()

        val result = syncService.mergeNovelPublic(
            localNovel,
            remoteNovel,
            emptyList(),
            emptyList(),
            emptyList(),
        )

        assertEquals(1, result.size)
        assertEquals("Novel 1", result[0].title)
    }

    @Test
    fun `testMergeCategories picks higher order`() {
        val localCategories = listOf(
            BackupCategory(name = "Action", order = 1),
            BackupCategory(name = "Comedy", order = 2),
        )
        val remoteCategories = listOf(
            BackupCategory(name = "Action", order = 2),
            BackupCategory(name = "Romance", order = 1),
        )

        val result = syncService.mergeCategoriesPublic(localCategories, remoteCategories)

        assertEquals(3, result.size)
        val actionCategory = result.find { it.name == "Action" }
        assertNotNull(actionCategory)
        assertEquals(2, actionCategory?.order)
    }

    @Test
    fun `testSyncData creation`() {
        val backup = Backup(
            backupManga = listOf(
                BackupManga(
                    url = "https://example.com/manga/1",
                    title = "Manga 1",
                    source = 1L,
                ),
            ),
        )
        val syncData = SyncData(
            deviceId = "test-device-id",
            backup = backup,
        )

        assertEquals("test-device-id", syncData.deviceId)
        assertNotNull(syncData.backup)
        assertEquals(1, syncData.backup?.backupManga?.size)
    }

    @Test
    fun `testFullBackupSyncData includes all content types`() {
        val backup = Backup(
            backupManga = listOf(
                BackupManga(
                    url = "https://example.com/manga/1",
                    title = "Manga 1",
                    source = 1L,
                ),
            ),
            backupAnime = listOf(
                BackupAnime(
                    url = "https://example.com/anime/1",
                    title = "Anime 1",
                    source = 1L,
                ),
            ),
            backupNovel = listOf(
                BackupNovel(
                    url = "https://example.com/novel/1",
                    title = "Novel 1",
                    source = 1L,
                ),
            ),
        )
        val syncData = SyncData(
            deviceId = "test-device-id",
            backup = backup,
        )

        assertEquals(1, syncData.backup?.backupManga?.size)
        assertEquals(1, syncData.backup?.backupAnime?.size)
        assertEquals(1, syncData.backup?.backupNovel?.size)
    }

    @Test
    fun `testMergeDiscoveryLists unions hidden titles and tags from both devices`() {
        val mergedHidden = syncService.mergeDiscoveryHiddenPublic(
            listOf(BackupDiscoveryHidden("anime", "local hide", 1L)),
            listOf(
                BackupDiscoveryHidden("anime", "local hide", 9L), // дубль — локальная запись выигрывает
                BackupDiscoveryHidden("novel", "remote hide", 2L),
            ),
        )
        assertEquals(2, mergedHidden.size)
        assertEquals(1L, mergedHidden.first { it.cleanTitle == "local hide" }.hiddenAt)
        assertEquals("novel", mergedHidden.first { it.cleanTitle == "remote hide" }.mediaType)

        val mergedTags = syncService.mergeDiscoveryTagsPublic(
            listOf(BackupDiscoveryTag("manga", "Гарем", 1L)),
            listOf(
                BackupDiscoveryTag("manga", "Гарем", 9L),
                BackupDiscoveryTag("manga", "Трагедия", 2L),
            ),
        )
        assertEquals(2, mergedTags.size)
    }

    @Test
    fun `testMergeMangaAnimeNovelAndReelsHistoryAndBookStateMerge`() {
        val localManga = listOf(
            BackupManga(
                url = "/m1",
                title = "Manga 1",
                source = 1L,
                version = 2,
                history = listOf(BackupHistory(url = "/c1", lastRead = 100L, readDuration = 50L)),
            ),
        )
        val remoteManga = listOf(
            BackupManga(
                url = "/m1",
                title = "Manga 1",
                source = 1L,
                version = 1,
                history = listOf(
                    BackupHistory(url = "/c1", lastRead = 300L, readDuration = 20L),
                    BackupHistory(url = "/c2", lastRead = 250L, readDuration = 40L),
                ),
            ),
        )
        val mergedManga = syncService.mergeMangaPublic(localManga, remoteManga, emptyList(), emptyList(), emptyList())
        assertEquals(2, mergedManga[0].history.size)
        assertEquals(300L, mergedManga[0].history.first { it.url == "/c1" }.lastRead)
        assertEquals(50L, mergedManga[0].history.first { it.url == "/c1" }.readDuration)

        val localAnime = listOf(
            BackupAnime(
                url = "/a1",
                title = "Anime 1",
                source = 2L,
                version = 1,
                history = listOf(BackupAnimeHistory(url = "/e1", lastRead = 500L, readDuration = 10L)),
            ),
        )
        val remoteAnime = listOf(
            BackupAnime(
                url = "/a1",
                title = "Anime 1",
                source = 2L,
                version = 3,
                history = listOf(BackupAnimeHistory(url = "/e2", lastRead = 600L, readDuration = 15L)),
            ),
        )
        val mergedAnime = syncService.mergeAnimePublic(localAnime, remoteAnime, emptyList(), emptyList(), emptyList())
        assertEquals(2, mergedAnime[0].history.size)

        val localNovel = listOf(
            BackupNovel(
                url = "/n1",
                title = "Novel 1",
                source = 3L,
                version = 2,
                chapters = listOf(BackupChapter(url = "/nc1", name = "Ch1", chapterNumber = 1f, version = 1)),
                history = listOf(BackupHistory(url = "/nc1", lastRead = 1000L, readDuration = 80L)),
                highlights = listOf(
                    BackupNovelHighlight(
                        chapterUrl = "/nc1",
                        blockIndex = 0,
                        charStart = 1,
                        charEndExclusive = 5,
                        normalizedText = "text",
                        colorArgb = 1L,
                        note = "",
                        createdAt = 0L,
                        updatedAt = 0L,
                    ),
                ),
                bookState = BackupNovelBookState(enabled = true, updatedAt = 50L, charOffset = 100L),
            ),
        )
        val remoteNovel = listOf(
            BackupNovel(
                url = "/n1",
                title = "Novel 1",
                source = 3L,
                version = 1,
                chapters = listOf(BackupChapter(url = "/nc2", name = "Ch2", chapterNumber = 2f, version = 1)),
                history = listOf(BackupHistory(url = "/nc2", lastRead = 2000L, readDuration = 30L)),
                highlights = listOf(
                    BackupNovelHighlight(
                        chapterUrl = "/nc2",
                        blockIndex = 1,
                        charStart = 2,
                        charEndExclusive = 6,
                        normalizedText = "other",
                        colorArgb = 2L,
                        note = "",
                        createdAt = 0L,
                        updatedAt = 0L,
                    ),
                ),
                bookState = BackupNovelBookState(enabled = true, updatedAt = 99L, charOffset = 500L),
            ),
        )
        val mergedNovel = syncService.mergeNovelPublic(localNovel, remoteNovel, emptyList(), emptyList(), emptyList())
        assertEquals(2, mergedNovel[0].chapters.size)
        assertEquals(2, mergedNovel[0].history.size)
        assertEquals(2, mergedNovel[0].highlights.size)
        assertEquals(500L, mergedNovel[0].bookState?.charOffset)

        val mergedReels = syncService.mergeReelsWatchHistoryPublic(
            listOf(BackupReelsWatchHistory(videoId = "v1", sourceId = 1L, videoUrl = "u1", watchedAt = 100L)),
            listOf(
                BackupReelsWatchHistory(videoId = "v1", sourceId = 1L, videoUrl = "u1", watchedAt = 200L),
                BackupReelsWatchHistory(videoId = "v2", sourceId = 1L, videoUrl = "u2", watchedAt = 150L),
            ),
        )
        assertEquals(2, mergedReels.size)
        assertEquals(200L, mergedReels.first { it.videoId == "v1" }.watchedAt)
    }

    private class TestSyncService(
        context: Context,
        json: Json,
        syncPreferences: SyncPreferences,
    ) : SyncService(context, json, syncPreferences) {
        override suspend fun doSync(syncData: SyncData): Backup? = null

        fun mergeMangaPublic(
            localMangaList: List<BackupManga>?,
            remoteMangaList: List<BackupManga>?,
            localCategories: List<BackupCategory>,
            remoteCategories: List<BackupCategory>,
            mergedCategories: List<BackupCategory>,
        ): List<BackupManga> = mergeMangaLists(
            localMangaList,
            remoteMangaList,
            localCategories,
            remoteCategories,
            mergedCategories,
        )

        fun mergeAnimePublic(
            localAnimeList: List<BackupAnime>?,
            remoteAnimeList: List<BackupAnime>?,
            localCategories: List<BackupCategory>,
            remoteCategories: List<BackupCategory>,
            mergedCategories: List<BackupCategory>,
        ): List<BackupAnime> = mergeAnimeLists(
            localAnimeList,
            remoteAnimeList,
            localCategories,
            remoteCategories,
            mergedCategories,
        )

        fun mergeNovelPublic(
            localNovelList: List<BackupNovel>?,
            remoteNovelList: List<BackupNovel>?,
            localCategories: List<BackupCategory>,
            remoteCategories: List<BackupCategory>,
            mergedCategories: List<BackupCategory>,
        ): List<BackupNovel> = mergeNovelLists(
            localNovelList,
            remoteNovelList,
            localCategories,
            remoteCategories,
            mergedCategories,
        )

        fun mergeCategoriesPublic(
            localCategoriesList: List<BackupCategory>?,
            remoteCategoriesList: List<BackupCategory>?,
        ): List<BackupCategory> = mergeCategoriesLists(localCategoriesList, remoteCategoriesList)

        fun mergeDiscoveryHiddenPublic(
            localList: List<BackupDiscoveryHidden>?,
            remoteList: List<BackupDiscoveryHidden>?,
        ): List<BackupDiscoveryHidden> = mergeDiscoveryHiddenLists(localList, remoteList)

        fun mergeDiscoveryTagsPublic(
            localList: List<BackupDiscoveryTag>?,
            remoteList: List<BackupDiscoveryTag>?,
        ): List<BackupDiscoveryTag> = mergeDiscoveryTagLists(localList, remoteList)

        fun mergeReelsWatchHistoryPublic(
            localList: List<BackupReelsWatchHistory>?,
            remoteList: List<BackupReelsWatchHistory>?,
        ): List<BackupReelsWatchHistory> = mergeReelsWatchHistoryLists(localList, remoteList)
    }
}
