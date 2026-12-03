package eu.kanade.tachiyomi.ui.player.loader

import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.ui.player.controls.components.sheets.HosterState
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.Request
import okhttp3.Response
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode
import java.util.concurrent.Executors

@Execution(ExecutionMode.CONCURRENT)
class EpisodeLoaderTest {

    @Test
    fun `loadHosterVideos keeps preloaded legacy videos unresolved until selection`() = runTest {
        val source = object : AnimeHttpSource() {
            override val name = "Test"
            override val baseUrl = "https://example.com"
            override val lang = "en"
            override val supportsLatest = false

            override fun popularAnimeRequest(page: Int): Request = error("Not used")

            override fun popularAnimeParse(response: Response): AnimesPage = error("Not used")

            override fun latestUpdatesRequest(page: Int): Request = error("Not used")

            override fun latestUpdatesParse(response: Response): AnimesPage = error("Not used")

            override fun searchAnimeRequest(
                page: Int,
                query: String,
                filters: AnimeFilterList,
            ): Request = error("Not used")

            override fun searchAnimeParse(response: Response): AnimesPage = error("Not used")

            override fun animeDetailsParse(response: Response): SAnime = error("Not used")

            override fun episodeListParse(response: Response): List<SEpisode> = error("Not used")

            override fun episodeVideoParse(response: Response): SEpisode = error("Not used")

            override fun seasonListParse(response: Response): List<SAnime> = error("Not used")

            override fun hosterListParse(response: Response): List<Hoster> = error("Not used")

            override fun videoListParse(response: Response, hoster: Hoster): List<Video> = error("Not used")

            override fun videoListParse(response: Response): List<Video> = error("Not used")

            override fun videoUrlParse(response: Response): String = error("Not used")

            override suspend fun getVideoUrl(video: Video): String = error("Should not eagerly resolve")
        }

        val unresolved = Video(
            url = "https://example.com/watch",
            quality = "1080p",
            videoUrl = "null",
        )
        val hoster = Hoster(
            hosterName = "AniStar",
            videoList = listOf(unresolved),
        )

        val state = EpisodeLoader.loadHosterVideos(source, hoster)
            .shouldBeInstanceOf<HosterState.Ready>()

        state.videoList.single().videoUrl shouldBe "null"
        state.videoList.single().url shouldBe "https://example.com/watch"
    }

    @Test
    fun `loadHosterVideos returns HosterState Error when hoster exceeds timeout`() = runTest {
        val slowSource = object : AnimeHttpSource() {
            override val name = "SlowTest"
            override val baseUrl = "https://example.com"
            override val lang = "en"
            override val supportsLatest = false

            override fun popularAnimeRequest(page: Int): Request = error("Not used")

            override fun popularAnimeParse(response: Response): AnimesPage = error("Not used")

            override fun latestUpdatesRequest(page: Int): Request = error("Not used")

            override fun latestUpdatesParse(response: Response): AnimesPage = error("Not used")

            override fun searchAnimeRequest(
                page: Int,
                query: String,
                filters: AnimeFilterList,
            ): Request = error("Not used")

            override fun searchAnimeParse(response: Response): AnimesPage = error("Not used")

            override fun animeDetailsParse(response: Response): SAnime = error("Not used")

            override fun episodeListParse(response: Response): List<SEpisode> = error("Not used")

            override fun episodeVideoParse(response: Response): SEpisode = error("Not used")

            override fun seasonListParse(response: Response): List<SAnime> = error("Not used")

            override fun hosterListParse(response: Response): List<Hoster> = error("Not used")

            override fun videoListParse(response: Response, hoster: Hoster): List<Video> = error("Not used")

            override fun videoListParse(response: Response): List<Video> = error("Not used")

            override fun videoUrlParse(response: Response): String = error("Not used")

            override suspend fun getVideoList(hoster: Hoster): List<Video> {
                delay(5_000L)
                return emptyList()
            }
        }

        val hoster = Hoster(
            hosterName = "StalledHoster",
            videoList = null,
        )

        val state = EpisodeLoader.loadHosterVideos(
            source = slowSource,
            hoster = hoster,
            timeoutMs = 50L,
        )
        state.shouldBeInstanceOf<HosterState.Error>()
        state.name shouldBe "StalledHoster"
    }

    @Test
    fun `loadHosterVideos dispatches getVideoList off the caller thread`() {
        val callerThreadName = "fake-main-thread"
        val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, callerThreadName)
        }
        val callerDispatcher = executor.asCoroutineDispatcher()
        var observedThreadName: String? = null
        val source = createThreadCapturingSource(
            onGetVideoList = {
                observedThreadName = Thread.currentThread().name
                listOf(Video(url = "https://example.com/v.mp4", quality = "1080p", videoUrl = "https://example.com/v.mp4"))
            },
        )
        val hoster = Hoster(hosterName = "TestHoster", videoList = null)

        try {
            val state = runBlocking(callerDispatcher) {
                EpisodeLoader.loadHosterVideos(source = source, hoster = hoster)
            }
            state.shouldBeInstanceOf<HosterState.Ready>()
            observedThreadName shouldNotBe null
            observedThreadName shouldNotBe callerThreadName
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `getResolvedVideo dispatches resolveVideo off the caller thread`() {
        val callerThreadName = "fake-main-thread"
        val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, callerThreadName)
        }
        val callerDispatcher = executor.asCoroutineDispatcher()
        var observedThreadName: String? = null
        val source = createThreadCapturingSource(
            onResolveVideo = { video ->
                observedThreadName = Thread.currentThread().name
                Video(
                    videoUrl = "https://example.com/resolved.mp4",
                    videoTitle = video.videoTitle,
                    initialized = true,
                )
            },
        )
        val unresolved = Video(
            videoUrl = "https://example.com/watch",
            videoTitle = "1080p",
            initialized = false,
        )

        try {
            val resolved = runBlocking(callerDispatcher) {
                HosterLoader.getResolvedVideo(source = source, video = unresolved)
            }
            resolved shouldNotBe null
            resolved?.videoUrl shouldBe "https://example.com/resolved.mp4"
            observedThreadName shouldNotBe null
            observedThreadName shouldNotBe callerThreadName
        } finally {
            executor.shutdownNow()
        }
    }

    private fun createThreadCapturingSource(
        onGetVideoList: suspend (Hoster) -> List<Video> = { emptyList() },
        onResolveVideo: suspend (Video) -> Video? = { it },
    ): AnimeHttpSource = object : AnimeHttpSource() {
        override val name = "ThreadCheck"
        override val baseUrl = "https://example.com"
        override val lang = "en"
        override val supportsLatest = false

        override fun popularAnimeRequest(page: Int): Request = error("Not used")

        override fun popularAnimeParse(response: Response): AnimesPage = error("Not used")

        override fun latestUpdatesRequest(page: Int): Request = error("Not used")

        override fun latestUpdatesParse(response: Response): AnimesPage = error("Not used")

        override fun searchAnimeRequest(
            page: Int,
            query: String,
            filters: AnimeFilterList,
        ): Request = error("Not used")

        override fun searchAnimeParse(response: Response): AnimesPage = error("Not used")

        override fun animeDetailsParse(response: Response): SAnime = error("Not used")

        override fun episodeListParse(response: Response): List<SEpisode> = error("Not used")

        override fun episodeVideoParse(response: Response): SEpisode = error("Not used")

        override fun seasonListParse(response: Response): List<SAnime> = error("Not used")

        override fun hosterListParse(response: Response): List<Hoster> = error("Not used")

        override fun videoListParse(response: Response, hoster: Hoster): List<Video> = error("Not used")

        override fun videoListParse(response: Response): List<Video> = error("Not used")

        override fun videoUrlParse(response: Response): String = error("Not used")

        override suspend fun getVideoList(hoster: Hoster): List<Video> = onGetVideoList(hoster)

        override suspend fun resolveVideo(video: Video): Video? = onResolveVideo(video)
    }
}
