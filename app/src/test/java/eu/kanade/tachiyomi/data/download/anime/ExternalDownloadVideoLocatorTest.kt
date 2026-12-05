package eu.kanade.tachiyomi.data.download.anime

import com.hippo.unifile.UniFile
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ExternalDownloadVideoLocatorTest {

    @TempDir
    lateinit var tempDir: File

    @Test
    fun `matches 1DM output with sanitized colon and double mkv mp4 extension`() {
        ExternalDownloadVideoLocator.matchesEpisodeCandidate(
            candidateFileName = "Ane Koi_ Suki Kirai Daisuki. - Episode 2.mkv.mp4",
            candidateParentDirName = "Videos",
            animeTitle = "Ane Koi: Suki Kirai Daisuki.",
            episodeName = "Episode 2",
        ) shouldBe true
    }

    @Test
    fun `matches standard mp4 and duplicate counter filenames without matching wrong episode numbers`() {
        ExternalDownloadVideoLocator.matchesEpisodeCandidate(
            candidateFileName = "Moto kare to wa Dekinakatta Sex Shite mo Ii Desu ka_ - Episode 1 (1).mp4",
            candidateParentDirName = "Videos",
            animeTitle = "Moto kare to wa Dekinakatta Sex Shite mo Ii Desu ka?",
            episodeName = "Episode 1",
        ) shouldBe true

        ExternalDownloadVideoLocator.matchesEpisodeCandidate(
            candidateFileName = "Ane Koi_ Suki Kirai Daisuki. - Episode 20.mp4",
            candidateParentDirName = "Videos",
            animeTitle = "Ane Koi: Suki Kirai Daisuki.",
            episodeName = "Episode 2",
        ) shouldBe false
    }

    @Test
    fun `matches episode saved inside anime subdirectory`() {
        ExternalDownloadVideoLocator.matchesEpisodeCandidate(
            candidateFileName = "Episode 2.mkv.mp4",
            candidateParentDirName = "Ane Koi_ Suki Kirai Daisuki.",
            animeTitle = "Ane Koi: Suki Kirai Daisuki.",
            episodeName = "Episode 2",
        ) shouldBe true
    }

    @Test
    fun `rejects nomedia, zero-byte files, and incomplete external download temp files`() {
        ExternalDownloadVideoLocator.isPlayableVideoFile(".nomedia", null, 128L) shouldBe false
        ExternalDownloadVideoLocator.isPlayableVideoFile("Episode 2.mp4", "video/mp4", 0L) shouldBe false
        ExternalDownloadVideoLocator.isPlayableVideoFile("Show - Episode 2_tmp.mkv", "video/x-matroska", 1024L) shouldBe false
        ExternalDownloadVideoLocator.isPlayableVideoFile("Show - Episode 2.mkv.idm", null, 4096L) shouldBe false
        ExternalDownloadVideoLocator.isPlayableVideoFile("Show - Episode 2.mp4.part", null, 4096L) shouldBe false
        ExternalDownloadVideoLocator.isPlayableVideoFile("Show - Episode 2.mkv.mp4", null, 4096L) shouldBe true
    }

    @Test
    fun `hasPlayableVideo ignores nomedia-only ghost directory and detects real video file`() {
        val ghostDir = File(tempDir, "Episode 2").apply {
            mkdirs()
            File(this, ".nomedia").writeText("")
        }
        val ghostUni = requireNotNull(UniFile.fromFile(ghostDir))
        ExternalDownloadVideoLocator.hasPlayableVideo(ghostUni) shouldBe false

        File(ghostDir, "Episode 2.mp4").writeBytes(byteArrayOf(1, 2, 3, 4))
        ExternalDownloadVideoLocator.hasPlayableVideo(ghostUni) shouldBe true
    }

    @Test
    fun `findMatchingVideoFile resolves real 1DM file and skips partial files in directory tree`() {
        val oneDmVideos = File(tempDir, "Download/1DM/Videos").apply { mkdirs() }
        File(oneDmVideos, "Ane Koi_ Suki Kirai Daisuki. - Episode 2.mkv.mp4.part")
            .writeBytes(byteArrayOf(1, 2, 3))
        val completed = File(oneDmVideos, "Ane Koi_ Suki Kirai Daisuki. - Episode 2.mkv.mp4").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4, 5))
        }

        val resolved = ExternalDownloadVideoLocator.findMatchingVideoFile(
            roots = listOf(oneDmVideos),
            animeTitle = "Ane Koi: Suki Kirai Daisuki.",
            episodeName = "Episode 2",
        )
        resolved shouldNotBe null
        resolved?.canonicalPath shouldBe completed.canonicalPath
    }
}
